package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.NoticeColumn
import com.acgurl.cucbell.parsing.NoticeDetail
import com.acgurl.cucbell.parsing.NoticeItem
import com.acgurl.cucbell.parsing.NoticePage
import com.acgurl.cucbell.parsing.PortalNormalizer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.math.ceil

/**
 * i.cuc.edu.cn 融合门户与校园通知公告客户端（v2.0 D11，对照引擎 portal.js 翻译）：
 * - `/casp/user/` 列表与栏目接口使用 `i.cuc.edu.cn` 会话 + `encoid = Base64(userAccount)`；
 * - `/ggll/loadNoticeDetailInfo.do` 详情接口需单独经 CAS 入口建立 `lwPsTzggApp` 微应用会话。
 */
class PortalClient(
    private val client: OkHttpClient,
    private val cookieStore: CookieStore? = null,
    private val origin: String = ORIGIN,
    private val ssoOrigin: String = SSO_ORIGIN,
) {

    private sealed interface PortalJsonResult {
        data object Unauthorized : PortalJsonResult
        data class Success(val json: JsonObject) : PortalJsonResult
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val portalHost: String = runCatching { URI(origin).host }.getOrNull() ?: "i.cuc.edu.cn"
    private val loginMutex = Mutex()
    private val noticeLoginMutex = Mutex()

    @Volatile
    private var loginGeneration: Long = 0L

    @Volatile
    private var noticeLoginGeneration: Long = 0L

    @Volatile
    private var cachedUserAccount: String? = null

    @Volatile
    private var noticeSessionVerified = false

    fun clearSessionCache() {
        cachedUserAccount = null
        noticeSessionVerified = false
    }

    suspend fun noticeColumns(): List<NoticeColumn> {
        val code = encoid()
        val genBefore = loginGeneration
        val encodedCode = URLEncoder.encode(code, StandardCharsets.UTF_8.name())
        val path = "$NOTICE_APP_BASE/casp/user/getColumnList.do?encoid=$encodedCode&data=%7B%7D"

        var result = getPortalJson(path, "校园公告栏目")
        if (result is PortalJsonResult.Unauthorized) {
            ensureLogin(force = true, expectedGeneration = genBefore)
            result = getPortalJson(path, "校园公告栏目")
        }
        val payload = when (result) {
            is PortalJsonResult.Unauthorized ->
                throw UpstreamException.SessionExpired("校园公告会话已过期，请续期或重新登录")
            is PortalJsonResult.Success -> result.json
        }
        verifyNoticeEnvelope(payload, "校园公告栏目")
        val rows = payload["data"] as? JsonArray ?: JsonArray(emptyList())
        return rows.mapNotNull { it as? JsonObject }.map(PortalNormalizer::normalizeNoticeColumn)
    }

    suspend fun notices(
        columnId: String? = null,
        page: Int = 1,
        pageSize: Int = 20,
    ): NoticePage {
        val code = encoid()
        val genBefore = loginGeneration
        val encodedCode = URLEncoder.encode(code, StandardCharsets.UTF_8.name())
        val path = "$NOTICE_APP_BASE/casp/user/getNoticeListByColumnId.do?encoid=$encodedCode&pageNum=$page&pageSize=$pageSize"
        val dataJson = if (!columnId.isNullOrBlank()) {
            buildJsonObject { put("LMDM", columnId) }.toString()
        } else {
            "{}"
        }

        var result = postPortalForm(path, dataJson, "校园公告列表")
        if (result is PortalJsonResult.Unauthorized) {
            ensureLogin(force = true, expectedGeneration = genBefore)
            result = postPortalForm(path, dataJson, "校园公告列表")
        }
        val payload = when (result) {
            is PortalJsonResult.Unauthorized ->
                throw UpstreamException.SessionExpired("校园公告会话已过期，请续期或重新登录")
            is PortalJsonResult.Success -> result.json
        }
        verifyNoticeEnvelope(payload, "校园公告列表")

        val total = (payload["totalCount"] as? JsonPrimitive)?.let {
            it.intOrNull ?: it.contentOrNull?.toIntOrNull()
        } ?: 0
        val totalPages = (payload["totalPage"] as? JsonPrimitive)?.let {
            it.intOrNull ?: it.contentOrNull?.toIntOrNull()
        } ?: if (total > 0) ceil(total.toDouble() / pageSize.coerceAtLeast(1)).toInt() else 0
        val rows = payload["data"] as? JsonArray ?: JsonArray(emptyList())
        val items = rows.mapNotNull { it as? JsonObject }.map(PortalNormalizer::normalizeNoticeItem)

        return NoticePage(
            columnId = columnId,
            page = page,
            pageSize = pageSize,
            total = total,
            totalPages = totalPages,
            items = items,
        )
    }

    suspend fun noticeDetail(noticeId: String): NoticeDetail {
        val cleanId = noticeId.trim()
        require(cleanId.isNotEmpty()) { "请提供公告 ID" }

        ensureNoticeLogin()
        val genBefore = noticeLoginGeneration
        val path = "$NOTICE_APP_BASE/ggll/loadNoticeDetailInfo.do"
        val dataJson = buildJsonObject { put("GGDM", cleanId) }.toString()

        var attempt = postPortalForm(
            path = path,
            dataJson = dataJson,
            label = "校园公告详情",
            ajax = true,
        )
        val needRetry = attempt is PortalJsonResult.Unauthorized ||
            (attempt is PortalJsonResult.Success && !isCodeZero(attempt.json["code"]))
        if (needRetry) {
            ensureNoticeLogin(force = true, expectedGeneration = genBefore)
            attempt = postPortalForm(
                path = path,
                dataJson = dataJson,
                label = "校园公告详情",
                ajax = true,
            )
        }

        val payload = when (attempt) {
            is PortalJsonResult.Unauthorized ->
                throw UpstreamException.SessionExpired("校园公告会话已过期，请续期或重新登录")
            is PortalJsonResult.Success -> attempt.json
        }
        verifyNoticeEnvelope(payload, "校园公告详情")
        val dataObj = payload["data"] as? JsonObject
        if (dataObj == null || (dataObj["GG_DATA"] == null && dataObj["GGDM"] == null)) {
            throw UpstreamException.UpstreamFailure("未找到公告：$cleanId")
        }
        return PortalNormalizer.normalizeNoticeDetail(dataObj)
    }

    fun resolveUrl(raw: String?): String? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { URI(origin).resolve(clean).toString() }.getOrNull() ?: clean
    }

    fun noticeWebUrl(item: NoticeItem): String {
        resolveUrl(item.mobileUrl)?.let { return it }
        resolveUrl(item.pcUrl)?.let { return it }
        return "$origin$NOTICE_APP_BASE/index.do"
    }

    private suspend fun encoid(): String {
        val account = ensureLogin()
        return Base64.getEncoder().encodeToString(account.toByteArray(StandardCharsets.UTF_8))
    }

    private suspend fun ensureLogin(force: Boolean = false, expectedGeneration: Long? = null): String {
        if (!force) {
            cachedUserAccount?.let { return it }
        }
        return loginMutex.withLock {
            if (!force) {
                cachedUserAccount?.let { return@withLock it }
                fetchLoginUser()?.let { account ->
                    cachedUserAccount = account
                    return@withLock account
                }
            } else if (expectedGeneration != null && loginGeneration != expectedGeneration) {
                cachedUserAccount?.let { return@withLock it }
            }

            if (force) {
                cookieStore?.clearDomain(portalHost)
                cachedUserAccount = null
                noticeSessionVerified = false
            }

            // 借助已有 CASTGC 通过 CAS 跳转建立 i.cuc.edu.cn 会话
            val serviceUrl = URLEncoder.encode("$origin/", StandardCharsets.UTF_8.name())
            val ssoReq = Request.Builder()
                .url("$ssoOrigin/authserver/login?service=$serviceUrl")
                .get()
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            val ssoResp = asTransport { UpstreamHttp.execute(client, ssoReq) }
            ssoResp.use {
                val finalUrl = it.request.url.toString()
                val html = asTransport { it.body.string() }
                if (LoginDetection.isSsoUrl(finalUrl) || LoginDetection.isLoginHtml(html)) {
                    cachedUserAccount = null
                    throw UpstreamException.SessionExpired("统一认证会话已过期，无法建立信息门户会话")
                }
            }

            val after = fetchLoginUser()
                ?: throw UpstreamException.SessionExpired("信息门户登录失败，请续期或重新登录")
            cachedUserAccount = after
            loginGeneration++
            runCatching { cookieStore?.flush() }
            after
        }
    }

    private suspend fun fetchLoginUser(): String? {
        val result = getPortalJson("/getLoginUser", "信息门户")
        if (result is PortalJsonResult.Unauthorized) return null
        val jsonObj = (result as PortalJsonResult.Success).json
        val errCode = (jsonObj["errcode"] as? JsonPrimitive)?.contentOrNull
        if (errCode != "0") {
            val errMsg = (jsonObj["errmsg"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: "信息门户返回错误码 $errCode"
            throw UpstreamException.UpstreamFailure(errMsg)
        }
        val data = jsonObj["data"] as? JsonObject ?: return null
        return (data["userAccount"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }

    private suspend fun ensureNoticeLogin(force: Boolean = false, expectedGeneration: Long? = null) {
        if (!force && noticeSessionVerified) return
        noticeLoginMutex.withLock {
            if (!force && noticeSessionVerified) return@withLock
            if (force && expectedGeneration != null && noticeLoginGeneration != expectedGeneration && noticeSessionVerified) {
                return@withLock
            }
            val serviceUrl = URLEncoder.encode("$origin$NOTICE_APP_BASE/index.do", StandardCharsets.UTF_8.name())
            val req = Request.Builder()
                .url("$ssoOrigin/authserver/login?service=$serviceUrl")
                .get()
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            val resp = asTransport { UpstreamHttp.execute(client, req) }
            resp.use {
                val finalUrl = it.request.url.toString()
                val html = asTransport { it.body.string() }
                if (LoginDetection.isSsoUrl(finalUrl) || LoginDetection.isLoginHtml(html)) {
                    noticeSessionVerified = false
                    throw UpstreamException.SessionExpired("统一认证会话已过期，无法建立校园公告会话")
                }
                if (it.code !in 200..299) {
                    noticeSessionVerified = false
                    throw UpstreamException.UpstreamFailure("校园公告登录入口返回 HTTP ${it.code}")
                }
                noticeSessionVerified = true
                noticeLoginGeneration++
                runCatching { cookieStore?.flush() }
            }
        }
    }

    private suspend fun getPortalJson(path: String, label: String): PortalJsonResult {
        val req = Request.Builder()
            .url("$origin$path")
            .get()
            .header("Accept", "application/json, text/plain, */*")
            .build()
        return executePortalJson(req, label)
    }

    private suspend fun postPortalForm(
        path: String,
        dataJson: String,
        label: String,
        ajax: Boolean = false,
    ): PortalJsonResult {
        val formBody = FormBody.Builder()
            .add("data", dataJson)
            .build()
        val builder = Request.Builder()
            .url("$origin$path")
            .post(formBody)
            .header("Accept", "application/json, text/plain, */*")
        if (ajax) {
            builder.header("X-Requested-With", "XMLHttpRequest")
        }
        return executePortalJson(builder.build(), label)
    }

    private suspend fun executePortalJson(request: Request, label: String): PortalJsonResult {
        val response = asTransport { UpstreamHttp.execute(client, request) }
        return response.use {
            val finalUrl = it.request.url.toString()
            if (it.code == 401 || it.code == 403 || LoginDetection.isSsoUrl(finalUrl)) {
                return@use PortalJsonResult.Unauthorized
            }
            val text = asTransport { it.body.string() }
            val trimmed = text.trim()
            if (LoginDetection.isLoginHtml(trimmed) || trimmed.startsWith("<")) {
                return@use PortalJsonResult.Unauthorized
            }
            if (trimmed.isEmpty()) {
                throw UpstreamException.UpstreamFailure("${label}返回空响应")
            }
            if (it.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("${label}返回 HTTP ${it.code}")
            }
            val obj = runCatching { json.parseToJsonElement(trimmed).jsonObject }
                .getOrElse { throw UpstreamException.UpstreamFailure("${label}返回了非 JSON 响应") }
            PortalJsonResult.Success(obj)
        }
    }

    private fun verifyNoticeEnvelope(payload: JsonObject, label: String) {
        if (!isCodeZero(payload["code"])) {
            val msg = (payload["msg"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: "${label}返回错误码 ${(payload["code"] as? JsonPrimitive)?.contentOrNull}"
            throw UpstreamException.UpstreamFailure(msg)
        }
    }

    private fun isCodeZero(elem: JsonElement?): Boolean {
        val prim = elem as? JsonPrimitive ?: return false
        return prim.contentOrNull?.trim() == "0"
    }

    companion object {
        const val ORIGIN = "https://i.cuc.edu.cn"
        const val SSO_ORIGIN = "https://sso.cuc.edu.cn"
        const val NOTICE_APP_BASE = "/qljggfw/sys/lwPsTzggApp"
    }
}
