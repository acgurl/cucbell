package com.acgurl.cucbell.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebSettings
import android.webkit.WebView
import com.acgurl.cucbell.net.UpstreamHttp

/**
 * 登录类 WebView 的统一安全策略。
 *
 * 登录页会承载 CAS 会话、第三方 Cookie 与 JavaScript，但又只需要访问学校域。
 * 因此：主框架导航只放行 `cuc.edu.cn` 及其子域；其余链接交给外部浏览器；
 * 同时收紧文件/内容访问、混合内容与多窗口等能力，降低被恶意页面借道取 Cookie 的面。
 */
object CucWebViewPolicy {

    private const val CUC_ROOT_DOMAIN = "cuc.edu.cn"

    fun configure(webView: WebView) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
            setSafeBrowsingEnabled(true)
        }
    }

    /**
     * 处理主框架导航；返回 true 表示应用已接管，WebView 不再自行加载。
     *
     * [extraAllowedDomains] 供校内邮箱等「上游不在 *.cuc.edu.cn」的官方页面使用：
     * 只放行调用方显式列出的根域及其子域，其余仍交给系统浏览器。
     */
    fun handleNavigation(
        webView: WebView,
        url: String?,
        extraAllowedDomains: Set<String> = emptySet(),
    ): Boolean {
        if (url.isNullOrBlank()) return false
        // 统一认证回跳 URL 的 query 可能带未编码的 `{}`（如活动平台 login?params={}），
        // java.net.URI 会直接抛异常并让学校域名被误判为外部链接；Android Uri 解析更宽松。
        val uri = runCatching { Uri.parse(url.trim()) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()

        // WebView 内部页面（about:blank 等）不拦。
        if (scheme == "about") return false
        if (scheme != "http" && scheme != "https") {
            openExternally(webView.context, url)
            return true
        }

        val host = uri.host?.lowercase()
        if (isCucHost(host) || isExtraAllowedHost(host, extraAllowedDomains)) {
            val upgraded = UpstreamHttp.upgradeCucCleartextUrl(url)
            if (upgraded != null && upgraded != url) {
                webView.loadUrl(upgraded)
                return true
            }
            return false
        }

        openExternally(webView.context, url)
        return true
    }

    fun isCucHost(host: String?): Boolean {
        val normalized = host?.lowercase() ?: return false
        return normalized == CUC_ROOT_DOMAIN || normalized.endsWith(".$CUC_ROOT_DOMAIN")
    }

    private fun isExtraAllowedHost(host: String?, domains: Set<String>): Boolean {
        val normalized = host?.lowercase() ?: return false
        return domains.any { domain ->
            val root = domain.lowercase().removePrefix(".")
            normalized == root || normalized.endsWith(".$root")
        }
    }

    private fun openExternally(context: Context, url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}