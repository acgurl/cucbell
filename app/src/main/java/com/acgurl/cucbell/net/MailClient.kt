package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.MailDetail
import com.acgurl.cucbell.parsing.MailFolder
import com.acgurl.cucbell.parsing.MailListPage
import com.acgurl.cucbell.parsing.normalizeMailDetail
import com.acgurl.cucbell.parsing.normalizeMailFolders
import com.acgurl.cucbell.parsing.normalizeMailList
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.net.URI
import java.net.URLDecoder

/**
 * 校内邮箱客户端（网易企业邮 Coremail JS6，只读，上游规范 §十一）。
 *
 * 1. 单点登录：`GET apps.cuc.edu.cn/api/sso/go/mail/`，跟随 CAS 302 链落地到
 *    `mail*.qiye.163.com`，从落地 URL、HTML 内联或 `Coremail.sid` Cookie 提取 `sid` 与邮箱原点；
 * 2. 短信 2FA：落地到 `entry.qiye.163.com/static/login/sms/...` 时抛出 [MailTwoFactorRequired]，
 *    由 UI 收集验证码，再调用 [sendSmsCode] / [submitSmsCode] 完成同一套登录；
 * 3. RPC：`POST {mailOrigin}/js6/s?sid=&func=`（`text/x-json`）。
 *
 * 只读红线：RPC 仅允许 `mbox:getAllFolders` / `mbox:listMessages` / `mbox:readMessage`；
 * 读信固定 `markRead=false`，本类不提供任何标记已读、发送、删除或改文件夹的请求。
 * 邮箱域名不在 `*.cuc.edu.cn` 内，因此这里只复用 CookieStore 的 CookieJar 能力，
 * 不把邮箱域加入教务登录的三域导入清单；所有请求由 App 直发，无中转。
 */
class MailClient(
    private val client: OkHttpClient,
    private val cookieStore: CookieStore? = null,
    private val appsOrigin: String = APPS_ORIGIN,
    private val entryOrigin: String = ENTRY_ORIGIN,
    private val hostAllowed: (String) -> Boolean = DEFAULT_HOST_POLICY,
) {

    /** 短信二次验证挑战（只把手机号交给 UI，账号名由客户端内部使用）。 */
    data class SmsChallenge(
        val url: String,
        val domain: String,
        val accountName: String,
        val mobile: String?,
        val force2fa: Boolean,
        internal val submitQuery: String,
    )

    enum class SmsCodeSendResult {
        SENT,
        TOO_FREQUENT,
        EXPIRED,
    }

    private data class Session(val origin: String, val sid: String)

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val loginMutex = Mutex()

    @Volatile
    private var session: Session? = null

    fun clearSessionCache() {
        session = null
    }

    /** 邮箱单点登录入口（带统一认证会话跟随 302）。 */
    fun loginEntryUrl(): String = "${appsOrigin.trimEnd('/')}/api/sso/go/mail/"

    /** 当前邮箱网页地址；会话尚未建立时返回 null。只用于在 CampusWebScreen 打开邮箱页面。 */
    fun webmailUrl(): String? {
        val active = session ?: return null
        val base = active.origin.toHttpUrlOrNull() ?: return null
        return base.newBuilder()
            .encodedPath("/js6/main.jsp")
            .query(null)
            .fragment(null)
            .addQueryParameter("sid", active.sid)
            .build()
            .toString()
    }

    /**
     * 发送短信验证码（分支 B）。
     * 返回码按上游：`0` 已发送、`2` 发送过于频繁、`1` 验证会话已过期。
     */
    suspend fun sendSmsCode(challenge: SmsChallenge): SmsCodeSendResult {
        val base = challenge.url.toHttpUrlOrNull()
            ?: entryOrigin.toHttpUrlOrNull()
            ?: throw UpstreamException.UpstreamFailure("缺少邮箱二次验证地址")
        val url = base.newBuilder()
            .encodedPath("/login/sms/send_code.jsp")
            .query(null)
            .fragment(null)
            .addQueryParameter("r", System.nanoTime().toString())
            .addQueryParameter("domain", challenge.domain)
            .addQueryParameter("account_name", challenge.accountName)
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "*/*")
            .header("Referer", challenge.url)
            .header("X-Requested-With", "XMLHttpRequest")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        response.use {
            val text = asTransport { it.body.string() }
            if (it.code == 401 || it.code == 403) {
                throw UpstreamException.SessionExpired("邮箱验证会话已过期")
            }
            if (LoginDetection.isLoginHtml(text)) {
                throw UpstreamException.SessionExpired("邮箱验证会话已过期")
            }
            return when (Regex("""^\s*(\d)""").find(text.trim())?.groupValues?.get(1)) {
                "0" -> SmsCodeSendResult.SENT
                "2" -> SmsCodeSendResult.TOO_FREQUENT
                "1" -> SmsCodeSendResult.EXPIRED
                else -> throw UpstreamException.UpstreamFailure("短信验证码发送失败")
            }
        }
    }

    /** 提交短信验证码；成功后建立邮箱会话并吸收新 Cookie。 */
    suspend fun submitSmsCode(challenge: SmsChallenge, code: String) {
        val base = challenge.url.toHttpUrlOrNull()
            ?: entryOrigin.toHttpUrlOrNull()
            ?: throw UpstreamException.UpstreamFailure("缺少邮箱二次验证地址")
        val url = base.newBuilder()
            .encodedPath("/login/mobileLogin")
            .encodedQuery(challenge.submitQuery)
            .fragment(null)
            .build()
        val form = FormBody.Builder()
            .add("domain", challenge.domain)
            .add("account_name", challenge.accountName)
            .add("_version", "")
            .add("autoEntry", "true")
            .add("code", code)
            .add("pass_2fa", if (challenge.force2fa) "" else "0")
            .build()
        val request = Request.Builder()
            .url(url)
            .post(form)
            .header("Referer", challenge.url)
            .header("X-Requested-With", "XMLHttpRequest")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        response.use {
            val finalUrl = it.request.url.toString()
            val text = asTransport { it.body.string() }
            if (it.code == 401 || it.code == 403) {
                throw UpstreamException.SessionExpired("邮箱验证会话已过期")
            }
            if (it.code in 300..399) {
                throw UpstreamException.UpstreamFailure("短信验证未完成（HTTP ${it.code}）")
            }
            if (finalUrl.contains("wrongcode", ignoreCase = true)) {
                throw UpstreamException.UpstreamFailure("验证码错误，请重新输入")
            }
            if (LoginDetection.isSsoUrl(finalUrl) || LoginDetection.isCasLoginUrl(finalUrl) ||
                LoginDetection.isLoginHtml(text)
            ) {
                throw UpstreamException.SessionExpired("统一认证会话已过期")
            }
            val fresh = extractSession(it.request.url, text)
                ?: throw UpstreamException.UpstreamFailure("短信验证未完成")
            loginMutex.withLock { session = fresh }
            cookieStore?.flushSafely()
        }
    }

    /** 文件夹列表与未读数（mbox:getAllFolders）。 */
    suspend fun folders(): List<MailFolder> {
        val payload = rpc(
            func = "mbox:getAllFolders",
            body = buildJsonObject {
                put("stats", true)
                put("threads", false)
            },
        )
        return normalizeMailFolders(payload["var"])
    }

    /** 收件列表（mbox:listMessages），start 从 0 开始，limit 为单页条数。 */
    suspend fun messages(
        folderId: String = "1",
        start: Int = 0,
        limit: Int = PAGE_SIZE,
        unreadOnly: Boolean = false,
    ): MailListPage {
        val safeStart = start.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, MAX_PAGE_SIZE)
        val body = buildJsonObject {
            put("fid", folderId)
            put("order", "date")
            put("desc", true)
            put("returnTotal", true)
            put("topFirst", true)
            put("start", safeStart)
            put("limit", safeLimit)
            if (unreadOnly) {
                putJsonObject("filter") {
                    putJsonObject("flags") {
                        put("read", false)
                    }
                }
            }
        }
        val root = rpc("mbox:listMessages", body)
        val items = normalizeMailList(root["var"])
        val total = (root["total"] as? JsonPrimitive)?.content?.trim()?.toIntOrNull()
        return MailListPage(items = items, total = total?.coerceAtLeast(items.size) ?: items.size)
    }

    /** 邮件详情（mbox:readMessage）；只读，永远 `markRead=false`。 */
    suspend fun detail(messageId: String): MailDetail {
        val safeId = messageId.trim().takeIf { it.isNotEmpty() }
            ?: throw UpstreamException.UpstreamFailure("邮件 id 为空")
        val root = rpc(
            func = "mbox:readMessage",
            body = buildJsonObject {
                put("id", safeId)
                put("mode", "both")
                put("markRead", false)
                put("autoName", true)
                put("returnImageInfo", true)
            },
        )
        return normalizeMailDetail(root["var"], fallbackId = safeId)
            ?: throw UpstreamException.UpstreamFailure("邮件详情为空或无法解析")
    }

    /* ── 会话建立与 RPC ── */

    private suspend fun ensureSession(): Session {
        session?.let { return it }
        return loginMutex.withLock {
            session?.let { return@withLock it }
            cookieStore?.ensureLoaded()
            val fresh = ssoLogin()
            session = fresh
            cookieStore?.flushSafely()
            fresh
        }
    }

    private suspend fun discardSession(expired: Session) {
        loginMutex.withLock {
            if (session?.sid == expired.sid && session?.origin == expired.origin) {
                session = null
            }
            hostOf(expired.origin)?.let { cookieStore?.clearDomain(it) }
        }
    }

    private suspend fun ssoLogin(): Session {
        val request = Request.Builder()
            .url(loginEntryUrl())
            .get()
            .header(
                "Accept",
                "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            )
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        response.use {
            val finalUrl = it.request.url.toString()
            val text = asTransport { it.body.string() }
            if (it.code == 401 || it.code == 403 ||
                LoginDetection.isSsoUrl(finalUrl) ||
                LoginDetection.isCasLoginUrl(finalUrl)
            ) {
                throw UpstreamException.SessionExpired("统一认证会话已过期，请先续期")
            }
            // 短信验证页可能带「登录」标题，必须按 URL 先判定 2FA，再落到通用登录页判定。
            if (isSmsChallenge(it.request.url)) {
                throw MailTwoFactorRequired(parseChallenge(it.request.url))
            }
            if (LoginDetection.isLoginHtml(text)) {
                throw UpstreamException.SessionExpired("统一认证会话已过期，请先续期")
            }
            if (it.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("邮箱单点登录返回 HTTP ${it.code}")
            }
            return extractSession(it.request.url, text)
                ?: throw UpstreamException.UpstreamFailure("邮箱单点登录未返回会话标识")
        }
    }

    private suspend fun rpc(func: String, body: JsonObject): JsonObject {
        val first = ensureSession()
        return try {
            rpcOnce(first, func, body)
        } catch (expired: UpstreamException.SessionExpired) {
            discardSession(first)
            val second = ensureSession()
            rpcOnce(second, func, body)
        }
    }

    private suspend fun rpcOnce(active: Session, func: String, body: JsonObject): JsonObject {
        val origin = active.origin
        val url = "$origin/js6/s".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("sid", active.sid)
            ?.addQueryParameter("func", func)
            ?.build()
            ?: throw UpstreamException.UpstreamFailure("邮箱接口地址无效")
        val request = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "text/x-json")
            .header("Origin", origin)
            .header("Referer", "$origin/js6/main.jsp?sid=${active.sid}")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        response.use {
            if (it.code == 401 || it.code == 403) {
                throw UpstreamException.SessionExpired("邮箱会话已过期")
            }
            val finalUrl = it.request.url.toString()
            val text = asTransport { it.body.string() }
            if (LoginDetection.isSsoUrl(finalUrl) || LoginDetection.isCasLoginUrl(finalUrl) ||
                LoginDetection.isLoginHtml(text)
            ) {
                throw UpstreamException.SessionExpired("邮箱会话已过期")
            }
            val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
                ?: throw UpstreamException.UpstreamFailure("邮箱接口返回了无法解析的数据")
            val code = (root["code"] as? JsonPrimitive)?.content?.trim()
            if (code?.uppercase() in INVALID_SESSION_CODES) {
                throw UpstreamException.SessionExpired("邮箱会话已过期")
            }
            if (code != null && code != "S_OK") {
                throw UpstreamException.UpstreamFailure("邮箱接口返回 $code")
            }
            if (code == null && root["var"] == null) {
                throw UpstreamException.UpstreamFailure("邮箱接口返回了无法解析的数据")
            }
            return root
        }
    }

    /* ── 落地解析 ── */

    private fun isSmsChallenge(url: HttpUrl): Boolean {
        val path = url.encodedPath.lowercase()
        return path.contains("/login/sms") ||
            path.contains("/static/login/sms") ||
            (url.queryParameter("account_name") != null && url.queryParameter("mobile") != null &&
                url.queryParameter("force2fa") != null)
    }

    private fun parseChallenge(url: HttpUrl): SmsChallenge {
        val domain = url.queryParameter("domain")?.takeIf { it.isNotBlank() }
            ?: throw UpstreamException.UpstreamFailure("邮箱二次验证缺少 domain 参数")
        val accountName = url.queryParameter("account_name")?.takeIf { it.isNotBlank() }
            ?: throw UpstreamException.UpstreamFailure("邮箱二次验证缺少 account_name 参数")
        return SmsChallenge(
            url = url.toString(),
            domain = domain,
            accountName = accountName,
            mobile = url.queryParameter("mobile")?.takeIf { it.isNotBlank() },
            force2fa = url.queryParameter("force2fa")?.let {
                it.equals("1", ignoreCase = true) || it.equals("true", ignoreCase = true)
            } ?: false,
            submitQuery = url.encodedQuery.orEmpty(),
        )
    }

    private fun extractSession(finalUrl: HttpUrl, body: String): Session? {
        val host = finalUrl.host.lowercase()
        if (!hostAllowed(host)) return null
        val origin = originOf(finalUrl) ?: return null
        val sid = finalUrl.queryParameter("sid")?.cleanSid()
            ?: cookieSid(host)
            ?: sidFromHtml(body)
            ?: return null
        return Session(origin = origin, sid = sid)
    }

    private fun originOf(url: HttpUrl): String? = runCatching {
        url.newBuilder()
            .encodedPath("/")
            .query(null)
            .fragment(null)
            .build()
            .toString()
            .trimEnd('/')
    }.getOrNull()

    private fun hostOf(origin: String): String? = runCatching { URI(origin).host }.getOrNull()?.lowercase()

    private fun cookieSid(host: String): String? {
        val cookies = cookieStore?.cookiesForDomain(host).orEmpty()
        cookies.firstOrNull { it.name.equals("Coremail.sid", ignoreCase = true) }
            ?.value
            ?.let { return it.cleanSid() ?: it.trim().takeIf { value -> value.isNotEmpty() } }
        cookies.firstOrNull { it.name.equals("Coremail", ignoreCase = true) }
            ?.value
            ?.let { value ->
                val decoded = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
                sidFromCookieValue(decoded)?.let { return it }
            }
        return null
    }

    private fun sidFromCookieValue(value: String): String? {
        val match = Regex("""(?:\bsid\b|Coremail\.sid)\s*[=:]\s*["']?([^"';&\s]+)""").find(value)
        return match?.groupValues?.get(1)?.cleanSid()
    }

    private fun sidFromHtml(body: String): String? {
        if (body.isEmpty()) return null
        val patterns = listOf(
            Regex("""(?:Coremail\.sid|(?<![A-Za-z0-9_.])sid)\s*[=:]\s*["']([^"']{4,})["']"""),
            Regex("""name=["']sid["'][^>]*value=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""[?&]sid=([^&"'<>\s]+)"""),
        )
        for (pattern in patterns) {
            pattern.find(body)?.groupValues?.get(1)?.cleanSid()?.let { return it }
        }
        return null
    }

    private fun String.cleanSid(): String? {
        val trimmed = trim().trim('"', '\'')
        if (trimmed.isEmpty()) return null
        val decoded = runCatching { URLDecoder.decode(trimmed, "UTF-8") }.getOrDefault(trimmed)
        return decoded.trim().takeIf { it.length >= 4 && !it.contains(' ') }
    }

    companion object {
        const val APPS_ORIGIN = "https://apps.cuc.edu.cn"
        const val ENTRY_ORIGIN = "https://entry.qiye.163.com"

        const val PAGE_SIZE = 30
        const val MAX_PAGE_SIZE = 100

        private val INVALID_SESSION_CODES = setOf(
            "FA_INVALID_SESSION",
            "FA_UNAUTHORIZED",
            "FA_SECURITY",
        )

        private val JSON_MEDIA_TYPE = "text/x-json; charset=UTF-8".toMediaType()

        /** 邮箱只允许网易企业邮域；测试可注入放宽策略。 */
        val DEFAULT_HOST_POLICY: (String) -> Boolean = { host ->
            val normalized = host.lowercase()
            normalized == "qiye.163.com" || normalized.endsWith(".qiye.163.com")
        }
    }
}

/** 分支 B：网易企业邮要求短信二次验证后才能建立邮箱会话。 */
class MailTwoFactorRequired(val challenge: MailClient.SmsChallenge) :
    UpstreamException("校内邮箱需要短信二次验证")