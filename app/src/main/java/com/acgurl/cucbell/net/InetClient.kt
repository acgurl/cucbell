package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.InetCenterData
import com.acgurl.cucbell.parsing.InetDetailLogPage
import com.acgurl.cucbell.parsing.InetHomeData
import com.acgurl.cucbell.parsing.InetNormalizer
import com.acgurl.cucbell.parsing.InetPackagesSummary
import com.acgurl.cucbell.parsing.InetPayLogPage
import com.acgurl.cucbell.parsing.decodeHtmlEntities
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * 深澜校园网自助服务平台客户端（v2.0 D11，对照引擎 inet.js 与 inet-auth.js 翻译）：
 * - 支持独立账密 + 图形验证码 + RSA-PKCS1 + 按需短信验证的原生登录；
 * - 严格区分校外网关/统一认证失效（[UpstreamException.SessionExpired]）与校园网平台自身未登录（[UpstreamException.InetAuthRequired]）。
 */
class InetClient(
    private val client: OkHttpClient,
    private val cookieStore: CookieStore,
    private val origin: String = ORIGIN,
) {

    data class InetLoginChallenge(
        val csrfToken: String,
        val publicKey: String,
        val captchaUrl: String,
        val captchaBytes: ByteArray,
    )

    sealed interface InetLoginOutcome {
        data object Success : InetLoginOutcome
        data class SmsRequired(
            val message: String,
            val username: String,
            val encryptedPassword: String,
            val verifyCode: String,
        ) : InetLoginOutcome
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val inetHost: String = runCatching { URI(origin).host }.getOrNull() ?: "inet.cuc.edu.cn"

    // ---- 原生登录流程（Yii2 表单 + RSA + 按需短信验证）----

    suspend fun startLoginChallenge(): InetLoginChallenge {
        // 仅清理校园网自身域 Cookie，保留 sso / ng1 网关 Cookie
        cookieStore.clearDomain(inetHost)
        val loginPageReq = Request.Builder()
            .url("$origin/")
            .get()
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()
        val loginResp = asTransport { UpstreamHttp.execute(client, loginPageReq) }
        val finalUrl: String
        val html: String
        val statusCode: Int
        loginResp.use {
            statusCode = it.code
            finalUrl = it.request.url.toString()
            html = asTransport { it.body.string() }
        }
        if (isInetGatewayAuthUrl(finalUrl, origin)) {
            throw UpstreamException.SessionExpired("校外访问校园网需要先续期统一认证")
        }
        if (statusCode !in 200..299) {
            throw UpstreamException.UpstreamFailure("校园网登录页返回 HTTP $statusCode")
        }

        val form = parseInetLoginForm(html)
        val captchaReqUrl = resolveUrl(origin, form.captchaUrl)
        val captchaReq = Request.Builder()
            .url(captchaReqUrl)
            .get()
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            .header("Referer", "$origin/")
            .build()
        val captchaResp = asTransport { UpstreamHttp.execute(client, captchaReq) }
        val captchaBytes = captchaResp.use {
            val capFinal = it.request.url.toString()
            if (isInetGatewayAuthUrl(capFinal, origin)) {
                throw UpstreamException.SessionExpired("校外访问校园网需要先续期统一认证")
            }
            if (it.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("校园网验证码加载失败（HTTP ${it.code}）")
            }
            asTransport { it.body.bytes() }
        }

        return InetLoginChallenge(
            csrfToken = form.csrfToken,
            publicKey = form.publicKey,
            captchaUrl = form.captchaUrl,
            captchaBytes = captchaBytes,
        )
    }

    suspend fun refreshCaptcha(challenge: InetLoginChallenge): ByteArray {
        val separator = if (challenge.captchaUrl.contains("?")) "&" else "?"
        val url = resolveUrl(origin, "${challenge.captchaUrl}${separator}t=${System.currentTimeMillis()}")
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            .header("Referer", "$origin/")
            .build()
        val resp = asTransport { UpstreamHttp.execute(client, req) }
        return resp.use {
            if (isInetGatewayAuthUrl(it.request.url.toString(), origin)) {
                throw UpstreamException.SessionExpired("校外访问校园网需要先续期统一认证")
            }
            if (it.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("刷新验证码失败（HTTP ${it.code}）")
            }
            asTransport { it.body.bytes() }
        }
    }

    suspend fun submitCredentials(
        challenge: InetLoginChallenge,
        username: String,
        password: String,
        verifyCode: String,
    ): InetLoginOutcome {
        val cleanUser = username.trim()
        val cleanCode = verifyCode.trim()
        require(cleanUser.isNotEmpty()) { "请输入校园网账号" }
        require(password.isNotEmpty()) { "请输入校园网密码" }
        require(cleanCode.isNotEmpty()) { "请输入图形验证码" }

        val encryptedPassword = runCatching {
            CampusCrypto.rsaPkcs1EncryptBase64(password, challenge.publicKey)
        }.getOrElse { err ->
            throw UpstreamException.UpstreamFailure("密码加密失败：${err.message ?: ""}".trim())
        }

        val formBody = FormBody.Builder()
            .add("_csrf-8800", challenge.csrfToken)
            .add("LoginForm[username]", cleanUser)
            .add("LoginForm[password]", encryptedPassword)
            .add("LoginForm[verifyCode]", cleanCode)
            .build()

        val validateReq = Request.Builder()
            .url("$origin/site/validate-user")
            .post(formBody)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("X-CSRF-Token", challenge.csrfToken)
            .header("Referer", "$origin/")
            .build()

        val resp = asTransport { UpstreamHttp.execute(client, validateReq) }
        val text = resp.use {
            if (isInetGatewayAuthUrl(it.request.url.toString(), origin)) {
                throw UpstreamException.SessionExpired("校外访问校园网需要先续期统一认证")
            }
            asTransport { it.body.string() }
        }

        val root = runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrElse { throw UpstreamException.UpstreamFailure("校园网登录校验响应无法解析") }
        val success = (root["success"] as? JsonPrimitive)?.booleanOrNull == true
        val message = (root["message"] as? JsonPrimitive)?.contentOrNull?.trim()
        if (!success) {
            throw UpstreamException.UpstreamFailure(message?.takeIf { it.isNotEmpty() } ?: "账号、密码或验证码错误")
        }

        val inputSms = (root["inputSms"] as? JsonPrimitive)?.booleanOrNull == true
        if (inputSms) {
            return InetLoginOutcome.SmsRequired(
                message = message?.takeIf { it.isNotEmpty() } ?: "请输入短信验证码",
                username = cleanUser,
                encryptedPassword = encryptedPassword,
                verifyCode = cleanCode,
            )
        }

        return finalizeLogin(
            challenge = challenge,
            username = cleanUser,
            encryptedPassword = encryptedPassword,
            verifyCode = cleanCode,
            smsCode = "",
        )
    }

    suspend fun submitSmsCode(
        challenge: InetLoginChallenge,
        pending: InetLoginOutcome.SmsRequired,
        smsCode: String,
    ): InetLoginOutcome.Success {
        val cleanSms = smsCode.trim()
        require(cleanSms.isNotEmpty()) { "请输入短信验证码" }

        val formBody = FormBody.Builder()
            .add("uname", pending.username)
            .add("code", cleanSms)
            .build()
        val req = Request.Builder()
            .url("$origin/site/validate-smscode")
            .post(formBody)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("X-CSRF-Token", challenge.csrfToken)
            .header("Referer", "$origin/")
            .build()

        val resp = asTransport { UpstreamHttp.execute(client, req) }
        val text = resp.use {
            if (isInetGatewayAuthUrl(it.request.url.toString(), origin)) {
                throw UpstreamException.SessionExpired("校外访问校园网需要先续期统一认证")
            }
            asTransport { it.body.string() }
        }

        val root = runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrElse { throw UpstreamException.UpstreamFailure("校园网短信校验响应无法解析") }
        val success = (root["success"] as? JsonPrimitive)?.booleanOrNull == true
        val message = (root["message"] as? JsonPrimitive)?.contentOrNull?.trim()
        if (!success) {
            throw UpstreamException.UpstreamFailure(message?.takeIf { it.isNotEmpty() } ?: "短信验证码错误")
        }

        return finalizeLogin(
            challenge = challenge,
            username = pending.username,
            encryptedPassword = pending.encryptedPassword,
            verifyCode = pending.verifyCode,
            smsCode = cleanSms,
        )
    }

    private suspend fun finalizeLogin(
        challenge: InetLoginChallenge,
        username: String,
        encryptedPassword: String,
        verifyCode: String,
        smsCode: String,
    ): InetLoginOutcome.Success {
        val submitBody = FormBody.Builder()
            .add("_csrf-8800", challenge.csrfToken)
            .add("LoginForm[username]", username)
            .add("LoginForm[password]", encryptedPassword)
            .add("LoginForm[verifyCode]", verifyCode)
            .add("LoginForm[smsCode]", smsCode)
            .build()

        val submitReq = Request.Builder()
            .url("$origin/")
            .post(submitBody)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Referer", "$origin/")
            .build()

        val submitResp = asTransport { UpstreamHttp.execute(client, submitReq) }
        submitResp.use {
            val finalUrl = it.request.url.toString()
            val html = asTransport { it.body.string() }
            if (isInetGatewayAuthUrl(finalUrl, origin)) {
                throw UpstreamException.SessionExpired("校外访问校园网需要先续期统一认证")
            }
            if (isInetLoginPage(finalUrl, html, origin)) {
                throw UpstreamException.UpstreamFailure("校园网登录未通过，请检查账号、密码或验证码")
            }
        }

        // 校验 /home 可正常访问
        val verifyReq = Request.Builder()
            .url("$origin/home")
            .get()
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()
        val verifyResp = asTransport { UpstreamHttp.execute(client, verifyReq) }
        verifyResp.use {
            val finalUrl = it.request.url.toString()
            val html = asTransport { it.body.string() }
            if (it.code != 200 || isInetLoginPage(finalUrl, html, origin)) {
                throw UpstreamException.UpstreamFailure("校园网登录成功但会话校验失败")
            }
        }

        cookieStore.flush()
        return InetLoginOutcome.Success
    }

    // ---- 业务 HTML 查询接口 ----

    suspend fun home(): InetHomeData =
        InetNormalizer.parseInetHome(getHtml("/home", "校园网首页"))

    suspend fun center(): InetCenterData =
        InetNormalizer.parseInetCenter(getHtml("/user/center", "校园网用户中心"))

    suspend fun packages(): InetPackagesSummary =
        InetNormalizer.parseInetPackages(getHtml("/user/package", "校园网套餐服务"))

    suspend fun detailLogs(page: Int = 1, pageSize: Int = 15): InetDetailLogPage {
        val html = getHtml("/log/detail?page=$page&per-page=$pageSize", "上网明细")
        return InetNormalizer.parseInetDetailLog(html, requestedPage = page, requestedSize = pageSize)
    }

    suspend fun payLogs(
        page: Int = 1,
        pageSize: Int = 15,
        recordType: String? = null,
    ): InetPayLogPage {
        val params = buildList {
            if (!recordType.isNullOrBlank()) {
                add("record_type=${URLEncoder.encode(recordType, StandardCharsets.UTF_8.name())}")
            }
            add("page=$page")
            add("per-page=$pageSize")
        }.joinToString("&")
        val html = getHtml("/log/pay?$params", "缴费清单")
        return InetNormalizer.parseInetPayLog(html, requestedPage = page, requestedSize = pageSize)
    }

    suspend fun getHtml(pathWithQuery: String, label: String = "校园网自助平台"): String {
        val request = Request.Builder()
            .url("$origin$pathWithQuery")
            .get()
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        return response.use {
            val finalUrl = it.request.url.toString()
            val html = asTransport { it.body.string() }
            if (isInetGatewayAuthUrl(finalUrl, origin)) {
                throw UpstreamException.SessionExpired("校外访问校园网需要先完成统一认证")
            }
            if (it.code == 401 || it.code == 403 || isInetLoginPage(finalUrl, html, origin)) {
                throw UpstreamException.InetAuthRequired()
            }
            if (it.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("${label}返回 HTTP ${it.code}")
            }
            html
        }
    }

    companion object {
        const val ORIGIN = "https://inet.cuc.edu.cn"
        const val LOGIN_URL = "$ORIGIN/login"
        private const val WENGINE_HOST = "ng1.cuc.edu.cn"

        data class ParsedLoginForm(
            val csrfToken: String,
            val publicKey: String,
            val captchaUrl: String,
        )

        fun isWengineAuthUrl(url: String?, baseOrigin: String = ORIGIN): Boolean {
            if (url.isNullOrBlank()) return false
            return runCatching {
                val base = URI(baseOrigin)
                val parsed = base.resolve(url.trim())
                val host = parsed.host?.lowercase().orEmpty()
                val path = parsed.path.orEmpty()
                host == WENGINE_HOST || path.contains("/wengine-auth/")
            }.getOrDefault(false)
        }

        fun isInetGatewayAuthUrl(url: String?, baseOrigin: String = ORIGIN): Boolean =
            LoginDetection.isSsoUrl(url) || isWengineAuthUrl(url, baseOrigin)

        fun isInetLoginPage(url: String?, html: String?, baseOrigin: String = ORIGIN): Boolean {
            if (!url.isNullOrBlank()) {
                val pathMatch = runCatching {
                    val base = URI(baseOrigin)
                    val parsed = base.resolve(url.trim())
                    val path = parsed.path.orEmpty()
                    path == "/login" || (path == "/" && hasLoginFormMarker(html))
                }.getOrDefault(false)
                if (pathMatch) return true
            }
            return hasLoginFormMarker(html)
        }

        private fun hasLoginFormMarker(html: String?): Boolean {
            if (html.isNullOrEmpty()) return false
            return Regex("""id=["']login-form["']""", RegexOption.IGNORE_CASE).containsMatchIn(html) ||
                Regex("""name=["']LoginForm\[username\]["']""", RegexOption.IGNORE_CASE).containsMatchIn(html)
        }

        internal fun parseInetLoginForm(html: String): ParsedLoginForm {
            val csrfMatch = Regex("""<meta\s+name=["']csrf-token["']\s+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)
                ?: Regex("""<input[^>]*name=["']_csrf-8800["'][^>]*value=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(html)
                ?: Regex("""<input[^>]*value=["']([^"']+)["'][^>]*name=["']_csrf-8800["']""", RegexOption.IGNORE_CASE)
                    .find(html)

            val pubMatch = Regex("""id=["']public["'][^>]*value=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)
                ?: Regex("""value=["']([^"']+)["'][^>]*id=["']public["']""", RegexOption.IGNORE_CASE)
                    .find(html)

            val captchaMatch = Regex("""id=["']loginform-verifycode-image["'][^>]*src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)

            if (csrfMatch == null || pubMatch == null) {
                throw UpstreamException.UpstreamFailure("校园网登录页解析失败，请稍后重试")
            }
            return ParsedLoginForm(
                csrfToken = decodeHtmlEntities(csrfMatch.groupValues[1]),
                publicKey = decodeHtmlEntities(pubMatch.groupValues[1]),
                captchaUrl = captchaMatch?.let { decodeHtmlEntities(it.groupValues[1]) } ?: "/site/captcha",
            )
        }

        internal fun resolveUrl(baseOrigin: String, relative: String): String {
            baseOrigin.toHttpUrlOrNull()?.let { baseHttpUrl ->
                UpstreamHttp.upgradeCleartextRedirectUrl(baseHttpUrl, relative)?.let { return it }
            }
            return runCatching { URI(baseOrigin).resolve(relative).toString() }
                .getOrElse { "$baseOrigin/${relative.trimStart('/')}" }
        }
    }
}
