package com.acgurl.cucbell.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * 统一认证保活探测（v2.0 §4.4，同构翻译引擎 auth/refresh.js ssoAlive）：
 * 发送 CookieStore 里的 CASTGC 探测统一认证本身（GET CAS 登录页带 service），
 * 不跟随重定向、不吸收本次响应 Cookie，仅看 Location 是否指向业务域且携带 ticket 参数。
 */
class SessionGuard(
    private val probeClient: OkHttpClient,
    private val casLoginUrl: String = CAS_LOGIN,
) {

    enum class ProbeResult {
        ALIVE,
        EXPIRED,
        NETWORK_ERROR,
    }

    suspend fun probe(): ProbeResult = withContext(Dispatchers.IO) {
        val loginUrl = "$casLoginUrl?service=$SERVICE_BKJW"
        val request = Request.Builder().url(loginUrl).get().build()
        try {
            // 走可取消的异步 execute：启动页对探测有时间上限，阻塞式 execute 无法被超时打断。
            UpstreamHttp.execute(probeClient, request).use { response ->
                val location = response.header("Location") ?: return@use ProbeResult.EXPIRED
                val baseUri = runCatching { java.net.URI(loginUrl) }.getOrNull() ?: return@use ProbeResult.EXPIRED
                val target = runCatching { baseUri.resolve(location) }.getOrNull() ?: return@use ProbeResult.EXPIRED
                if (LoginDetection.isSsoUrl(target.toString())) return@use ProbeResult.EXPIRED
                val hasTicket = target.rawQuery.orEmpty().split('&').any { param ->
                    val name = param.substringBefore('=')
                    val value = param.substringAfter('=', "")
                    name == "ticket" && value.isNotBlank()
                }
                if (hasTicket) ProbeResult.ALIVE else ProbeResult.EXPIRED
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: IOException) {
            ProbeResult.NETWORK_ERROR
        } catch (_: Exception) {
            ProbeResult.EXPIRED
        }
    }

    suspend fun ssoAlive(): Boolean = probe() == ProbeResult.ALIVE

    companion object {
        const val CAS_LOGIN = "https://sso.cuc.edu.cn/authserver/login"
        const val SERVICE_BKJW =
            "https%3A%2F%2Fbkjw.cuc.edu.cn%2Fdtjwapp%2Fsys%2Fwdkb%2F*default%2Findex.do"
    }
}
