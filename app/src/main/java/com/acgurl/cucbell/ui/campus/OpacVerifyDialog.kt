package com.acgurl.cucbell.ui.campus

import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.R
import com.acgurl.cucbell.net.OpacClient
import com.acgurl.cucbell.ui.components.CucWebViewPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 图书馆 WAF 人机检测桥：在 WebView 中过掉 `wengine-auth` 挑战，
 * 把 `wengine_new_ticket` / `JSESSIONID` 与统一认证 Cookie 导入 CookieStore，
 * 后续检索和读者登录都走 OkHttp。
 *
 * 只加载 `lib.cuc.edu.cn` 首页；不在这里做 CAS 登录，读者票据由 [OpacClient] 原生换取。
 */
@Composable
internal fun OpacVerifyDialog(
    onVerified: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var exported by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }

    val verifyingText = stringResource(R.string.ui_opac_027)
    val failedText = stringResource(R.string.ui_opac_031)

    fun exportAndFinish() {
        if (exported || busy) return
        busy = true
        errorMessage = null
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val cm = CookieManager.getInstance()
                    cm.flush()
                    val libCookie = cm.getCookie("https://${OpacClient.HOST}/")
                    if (libCookie.isNullOrBlank() || !libCookie.contains("wengine_new_ticket=")) {
                        return@runCatching false
                    }
                    val store = AppGraph.cookieStore
                    store.ensureLoaded()
                    store.importFromWebViewHeader(libCookie, OpacClient.HOST)
                    store.importFromWebViewHeader(
                        cm.getCookie("https://sso.cuc.edu.cn/authserver/login"),
                        "sso.cuc.edu.cn",
                    )
                    store.flushSafely()
                    true
                }.getOrDefault(false)
            }
            busy = false
            if (ok) {
                exported = true
                onVerified()
            } else {
                errorMessage = failedText
            }
        }
    }

    fun startChecking() {
        if (checking || exported) return
        checking = true
        statusMessage = verifyingText
        scope.launch {
            val cookieReady = withContext(Dispatchers.IO) {
                repeat(60) {
                    val header = CookieManager.getInstance().getCookie("https://${OpacClient.HOST}/")
                    if (header != null &&
                        header.contains("wengine_new_ticket=") &&
                        header.contains("JSESSIONID=")
                    ) {
                        return@withContext true
                    }
                    delay(500)
                }
                false
            }
            checking = false
            statusMessage = null
            if (cookieReady) {
                exportAndFinish()
            } else {
                errorMessage = failedText
            }
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val store = AppGraph.cookieStore
            store.ensureLoaded()
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            for (cookie in store.cookiesForDomain("sso.cuc.edu.cn")) {
                cm.setCookie(
                    "https://sso.cuc.edu.cn${cookie.path}",
                    "${cookie.name}=${cookie.value}; Path=${cookie.path}",
                )
            }
            for (cookie in store.cookiesForDomain(OpacClient.HOST)) {
                cm.setCookie(
                    "https://${OpacClient.HOST}${cookie.path}",
                    "${cookie.name}=${cookie.value}; Path=${cookie.path}",
                )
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

    BackHandler { onDismiss() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.ui_opac_030),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.ui_opac_036),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = statusMessage ?: stringResource(R.string.ui_opac_037),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                }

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

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    if (!ready) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    } else {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                    CucWebViewPolicy.configure(this)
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
                                            if (!request.isForMainFrame) return false
                                            return CucWebViewPolicy.handleNavigation(
                                                view,
                                                request.url.toString(),
                                            )
                                        }

                                        override fun onPageFinished(view: WebView, url: String?) {
                                            super.onPageFinished(view, url)
                                            startChecking()
                                        }
                                    }
                                    webView = this
                                    loadUrl("https://${OpacClient.HOST}/")
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                errorMessage?.let { message ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = { exportAndFinish() },
                        enabled = ready && !busy && !exported,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInBrowser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.ui_opac_029))
                    }
                    TextButton(
                        onClick = onDismiss,
                        enabled = !busy,
                    ) {
                        Text(stringResource(R.string.ui_opac_030))
                    }
                }
            }
        }
    }
}