package com.acgurl.cucbell.ui.campus

import com.acgurl.cucbell.sync.*

import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.R
import com.acgurl.cucbell.net.InetClient
import com.acgurl.cucbell.net.UpstreamHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URI

/**
 * 校园网自助平台网页登录兜底页：
 * 反向注入 sso / ng1 Cookie 后加载 inet.cuc.edu.cn/login，落地 /home 自动导入 Cookie 并刷新校园网数据。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InetWebLoginScreen(
    onBack: () -> Unit,
    onLoggedIn: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var exportStarted by remember { mutableStateOf(false) }

    fun exportAndFinish() {
        if (exportStarted) return
        exportStarted = true
        working = true
        errorMessage = null
        scope.launch {
            withContext(Dispatchers.IO) {
                val cm = CookieManager.getInstance()
                cm.flush()
                val store = AppGraph.cookieStore
                store.ensureLoaded()
                store.importFromWebViewHeader(cm.getCookie("https://inet.cuc.edu.cn/home"), "inet.cuc.edu.cn")
                store.importFromWebViewHeader(cm.getCookie("https://ng1.cuc.edu.cn/"), "ng1.cuc.edu.cn")
                store.flush()
                runCatching {
                    cm.removeAllCookies(null)
                    cm.removeSessionCookies(null)
                    cm.flush()
                }
            }
            runCatching { AppGraph.campusRepository.onInetWebLoginSuccess() }
                .onSuccess {
                    working = false
                    onLoggedIn()
                }
                .onFailure { err ->
                    exportStarted = false
                    working = false
                    errorMessage = err.message ?: "未检测到校园网登录状态，请确认已进入首页后重试"
                }
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val store = AppGraph.cookieStore
            store.ensureLoaded()
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            for (domain in listOf("sso.cuc.edu.cn", "ng1.cuc.edu.cn")) {
                for (c in store.cookiesForDomain(domain)) {
                    cm.setCookie("https://$domain${c.path}", "${c.name}=${c.value}; Path=${c.path}")
                }
            }
            cm.flush()
        }
        ready = true
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.let { wv ->
                wv.stopLoading()
                wv.webChromeClient = null
                wv.destroy()
            }
            webView = null
        }
    }

    BackHandler(enabled = canGoBack) {
        webView?.goBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.campus_inet_web_login_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "inet.cuc.edu.cn · 登录后自动导入会话",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { webView?.loadUrl(InetClient.LOGIN_URL) }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "刷新页面",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            } else {
                Spacer(modifier = Modifier.height(2.dp))
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                errorMessage?.let { msg ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    ),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (!ready || working) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        } else {
                            AndroidView(
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                        )
                                        settings.javaScriptEnabled = true
                                        settings.domStorageEnabled = true
                                        val web = this
                                        CookieManager.getInstance().apply {
                                            setAcceptCookie(true)
                                            setAcceptThirdPartyCookies(web, true)
                                        }
                                        webChromeClient = object : WebChromeClient() {
                                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                                loadProgress = newProgress
                                            }
                                        }
                                        webViewClient = object : WebViewClient() {
                                            override fun shouldOverrideUrlLoading(
                                                view: WebView,
                                                request: WebResourceRequest,
                                            ): Boolean {
                                                if (request.isForMainFrame) {
                                                    val upgraded = UpstreamHttp.upgradeCucCleartextUrl(
                                                        request.url.toString(),
                                                    )
                                                    if (upgraded != null) {
                                                        view.loadUrl(upgraded)
                                                        return true
                                                    }
                                                }
                                                return false
                                            }

                                            override fun onPageFinished(view: WebView, url: String?) {
                                                super.onPageFinished(view, url)
                                                canGoBack = view.canGoBack()
                                                if (isInetHomeLanding(url)) {
                                                    exportAndFinish()
                                                }
                                            }
                                        }
                                        webView = this
                                        loadUrl(InetClient.LOGIN_URL)
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }

                FilledTonalButton(
                    onClick = ::exportAndFinish,
                    enabled = ready && !working,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(stringResource(R.string.login_manual_confirm))
                }
            }
        }
    }
}

private fun isInetHomeLanding(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return runCatching {
        val uri = URI(url.trim())
        val host = uri.host?.lowercase()
        val path = uri.path.orEmpty()
        host == "inet.cuc.edu.cn" && (path.startsWith("/home") || path.startsWith("/user/"))
    }.getOrDefault(false)
}
