package com.acgurl.cucbell.net

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 上游 HTTP 封装（v2.0 D11，对齐引擎 http.js）：
 * Chrome 桌面 UA + zh-CN Accept-Language + 20s 超时；业务请求跟随重定向（OkHttp 默认）。
 */
object UpstreamHttp {

    /** 与引擎 http.js 的 UA 保持一致，避免上游风控（设计 §5.4）。 */
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"

    const val ACCEPT_LANGUAGE = "zh-CN,zh;q=0.9,en;q=0.8"

    /**
     * 全 App 共用的基础客户端：只包含超时与请求头/重定向修正拦截器。
     * 各业务客户端从它 `newBuilder()` 派生，共用同一个 Dispatcher 与连接池，
     * 避免 4 个独立客户端各自维护空闲连接与线程池。
     */
    private val baseClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val builder = chain.request().newBuilder()
                if (chain.request().header("User-Agent") == null) {
                    builder.header("User-Agent", USER_AGENT)
                }
                if (chain.request().header("Accept-Language") == null) {
                    builder.header("Accept-Language", ACCEPT_LANGUAGE)
                }
                chain.proceed(builder.build())
            }
            .addNetworkInterceptor { chain ->
                val req = chain.request()
                val resp = chain.proceed(req)
                upgradeCleartextRedirectResponse(req, resp)
            }
            .build()
    }

    /** 业务客户端：走指定 CookieJar，跟随重定向由调用方决定。 */
    fun newClient(cookieJar: CookieJar, followRedirects: Boolean = true): OkHttpClient =
        baseClient.newBuilder()
            .cookieJar(cookieJar)
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)
            .build()

    /** 将学校域（cuc.edu.cn / *.cuc.edu.cn）默认端口的明文 http:// 链接升级为 https://。 */
    fun upgradeCucCleartextUrl(url: String): String? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "http" || parsed.port != 80) return null
        val host = parsed.host.lowercase()
        if (host != "cuc.edu.cn" && !host.endsWith(".cuc.edu.cn")) return null
        return parsed.newBuilder().scheme("https").port(443).build().toString()
    }

    /** 若 HTTPS 请求收到降级至同主机或 *.cuc.edu.cn 默认端口的 http:// 重定向，升级为 https://。 */
    internal fun upgradeCleartextRedirectUrl(requestUrl: HttpUrl, location: String): String? {
        if (!requestUrl.isHttps) return null
        val resolved = requestUrl.resolve(location) ?: return null
        if (resolved.scheme != "http" || resolved.port != 80) return null
        val host = resolved.host.lowercase()
        if (!host.equals(requestUrl.host, ignoreCase = true) &&
            host != "cuc.edu.cn" &&
            !host.endsWith(".cuc.edu.cn")
        ) {
            return null
        }
        return resolved.newBuilder().scheme("https").port(443).build().toString()
    }

    /** 仅替换重定向响应的 Location 头为 HTTPS，保留 Set-Cookie 与响应体。 */
    internal fun upgradeCleartextRedirectResponse(request: Request, response: Response): Response {
        if (!response.isRedirect) return response
        val location = response.header("Location") ?: return response
        val upgraded = upgradeCleartextRedirectUrl(request.url, location) ?: return response
        return response.newBuilder().header("Location", upgraded).build()
    }

    /**
     * 主线程安全且可取消的请求：走 OkHttp 异步队列，不占用协程线程；
     * 协程取消时立即 `call.cancel()`，避免切页/退出后请求仍在后台跑完。
     */
    suspend fun execute(client: OkHttpClient, request: Request): Response =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isCancelled) return
                        continuation.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (continuation.isCancelled) {
                            // 协程已取消：丢弃响应，避免连接泄漏
                            response.close()
                        } else {
                            continuation.resume(response)
                        }
                    }
                },
            )
        }
}

/** 上游统一错误分级（设计 §5.4：会话失效 / 业务失败 / 网络/协议异常 三类）。 */
sealed class UpstreamException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** 会话失效（需前台 WebView 续期或重新登录，设计 §4.3/D12）。 */
    class SessionExpired(message: String = "会话已过期，请续期或重新登录") : UpstreamException(message)

    /** 图书馆 OPAC 的 WAF 人机检测：需由前台 WebView 完成一次挑战并导出 Cookie。 */
    class OpacVerificationRequired(message: String = "需要先通过图书馆人机检测") : UpstreamException(message)

    /** 校园网自助平台独立会话未登录或过期（不影响 CAS，仅需校园网登录）。 */
    open class InetAuthRequired(message: String = "校园网自助平台未登录或会话已过期") : UpstreamException(message)

    /** 校园网本地已存凭据但仍需图形/短信验证才能完成续期。 */
    class InetReauthRequired(
        val challenge: InetClient.InetLoginChallenge,
        val savedUsername: String,
        val smsPending: InetClient.InetLoginOutcome.SmsRequired? = null,
        message: String = "校园网会话已过期，请输入图形验证码快速续期",
    ) : InetAuthRequired(message)

    /** 校园网使用本地存储账密自动登录失败（例如密码已变更）。 */
    class InetAutoLoginFailed(message: String) : InetAuthRequired(message)

    /** 上游业务失败（code != 0、extParams.code != 1、HTTP >= 400 等）。 */
    class UpstreamFailure(message: String) : UpstreamException(message)

    /** 网络 / 解析异常。 */
    class Transport(cause: Throwable) : UpstreamException(cause.message ?: "网络错误", cause)
}

/** 登录态探测的纯函数（同构翻译自引擎 util.js isSsoUrl / http.js isLoginHtml）。 */
object LoginDetection {

    private val SSO_HOST = "sso.cuc.edu.cn"
    private val CAS_LOGIN_URL_REGEX = Regex("""/authserver/login(?:\b|[?#])""", RegexOption.IGNORE_CASE)
    private val LOGIN_FORM_REGEX =
        Regex("""<form[^>]*action=["'][^"']*/authserver/login""", RegexOption.IGNORE_CASE)
    private val PWD_SALT_REGEX = Regex("""id=["']pwdEncryptSalt["']""", RegexOption.IGNORE_CASE)
    private val LOGIN_TITLE_REGEX =
        Regex("""<title[^>]*>\s*(统一身份认证|登录)\s*</title>""", RegexOption.IGNORE_CASE)

    fun isSsoUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return runCatching { java.net.URI(url.trim()).host?.lowercase() == SSO_HOST }.getOrDefault(false)
    }

    /** 判定 URL 是否为 CAS 登录页路径（用于 sso.cuc.edu.cn 同域业务接口，不能仅凭域名判定）。 */
    fun isCasLoginUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return CAS_LOGIN_URL_REGEX.containsMatchIn(url)
    }

    /** 引擎 isLoginHtml 的三特征判定（登录表单 / 加密盐 / 登录标题）。 */
    fun isLoginHtml(html: String?): Boolean {
        if (html.isNullOrEmpty()) return false
        if (LOGIN_FORM_REGEX.containsMatchIn(html)) return true
        if (PWD_SALT_REGEX.containsMatchIn(html)) return true
        return LOGIN_TITLE_REGEX.containsMatchIn(html)
    }
}

/** 网络调用统一包装：IOException → Transport（挂起块）。 */
internal suspend fun <T> asTransport(block: suspend () -> T): T = try {
    block()
} catch (error: IOException) {
    throw UpstreamException.Transport(error)
}
