package com.acgurl.cucbell.ui.login

import android.app.Application
import android.content.Context
import android.webkit.CookieManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.sync.SyncCoordinator
import com.acgurl.cucbell.util.AppLog
import com.acgurl.cucbell.util.CasEndpoints
import com.acgurl.cucbell.util.LandingDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

/**
 * 登录流（v2.0 §4.1 / §4.3，Cookie 全量继承）：
 * - 修复竞态：仅在 CookieStore 读取与反向注入全部完成后再 emit [readyUrl] 启动 WebView；
 * - 登录模式：CAS 登录 → 教务壳页落地 → 追访畅课入口 → 三域导出 + 首次同步；
 * - 续期模式：反向注入 CASTGC 后静默加载教务壳页，CASTGC 失效则自动切回标准登录流。
 */
class LoginViewModel(application: Application) : AndroidViewModel(application) {

    sealed interface UiState {
        data object Idle : UiState
        data class Working(val message: String) : UiState
        data class Error(val message: String) : UiState
        data class Success(val summary: SyncCoordinator.SyncReport?) : UiState
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    /** 初始加载 URL；null 表示仍在准备会话/反向注入 Cookie，WebView 必须等待非空后再加载。 */
    private val _readyUrl = MutableStateFlow<String?>(null)
    val readyUrl: StateFlow<String?> = _readyUrl.asStateFlow()

    private val _isRenewMode = MutableStateFlow(false)
    val isRenewMode: StateFlow<Boolean> = _isRenewMode.asStateFlow()

    private val _hop = MutableStateFlow<String?>(null)
    val hop: StateFlow<String?> = _hop.asStateFlow()

    private val _reloadRequest = MutableStateFlow<Pair<Int, String>?>(null)
    val reloadRequest: StateFlow<Pair<Int, String>?> = _reloadRequest.asStateFlow()

    private var renewMode = false
    private var hopSent = false
    private var exportStarted = false
    private var hopFallbackJob: Job? = null
    private var reloadSeq = 0

    init {
        viewModelScope.launch {
            val store = AppGraph.cookieStore
            store.ensureLoaded()
            if (store.hasSsoToken()) {
                renewMode = true
                _isRenewMode.value = true
                withContext(Dispatchers.IO) { injectCookiesIntoWebView(store) }
                _readyUrl.value = BKJW_SHELL_URL
            } else {
                renewMode = false
                _isRenewMode.value = false
                _readyUrl.value = CasEndpoints.CAS_LOGIN_URL
            }
        }
    }

    fun onWebViewPageFinished(url: String?, activityContext: Context? = null) {
        if (url.isNullOrBlank()) return
        when {
            // 续期模式如果被 CAS 拦在登录表单，说明 CASTGC 已彻底失效，无缝切回正常登录流
            renewMode && LandingDetector.isSsoPage(url) -> {
                renewMode = false
                _isRenewMode.value = false
                _uiState.value = UiState.Idle
            }
            LandingDetector.isBkjwLanding(url) && !renewMode && !hopSent -> {
                hopSent = true
                _uiState.value = UiState.Working(appString(R.string.ui_login_003))
                _hop.value = CasEndpoints.LMS_LOGIN_ENTRY_URL
                scheduleHopFallback(activityContext)
            }
            LandingDetector.isCoursesLanding(url) && !renewMode -> {
                exportAndSync(activityContext)
            }
            LandingDetector.isCoursesLoginPage(url) && !renewMode && !exportStarted -> {
                _uiState.value = UiState.Working(appString(R.string.ui_login_004))
            }
            renewMode && (LandingDetector.isBkjwLanding(url) || LandingDetector.isCoursesLanding(url)) -> {
                exportAndSync(activityContext)
            }
        }
    }

    private fun scheduleHopFallback(activityContext: Context?) {
        hopFallbackJob?.cancel()
        hopFallbackJob = viewModelScope.launch {
            delay(HOP_FALLBACK_MILLIS)
            if (!exportStarted) {
                AppLog.w("Login", appString(R.string.ui_login_005))
                exportAndSync(activityContext)
            }
        }
    }

    fun onManualLoginConfirm(activityContext: Context? = null) {
        when (_uiState.value) {
            is UiState.Idle, is UiState.Error, is UiState.Working -> exportAndSync(activityContext)
            is UiState.Success -> Unit
        }
    }

    fun reloadLoginPage() {
        hopFallbackJob?.cancel()
        hopSent = false
        exportStarted = false
        renewMode = false
        _isRenewMode.value = false
        _uiState.value = UiState.Idle
        reloadSeq += 1
        _reloadRequest.value = reloadSeq to CasEndpoints.CAS_LOGIN_URL
    }

    fun consumeHop() {
        _hop.value = null
    }

    fun consumeReload() {
        _reloadRequest.value = null
    }

    private fun exportAndSync(activityContext: Context?) {
        if (exportStarted) return
        exportStarted = true
        hopFallbackJob?.cancel()
        _uiState.value = UiState.Working(appString(R.string.ui_login_006))

        viewModelScope.launch {
            val store = AppGraph.cookieStore
            withContext(Dispatchers.IO) {
                val cookieManager = CookieManager.getInstance()
                cookieManager.flush()
                // 探针 URL 覆盖各域真实 Path（设计 §4.2）
                store.importFromWebViewHeader(
                    cookieManager.getCookie("https://sso.cuc.edu.cn/authserver/login"),
                    "sso.cuc.edu.cn",
                )
                store.importFromWebViewHeader(
                    cookieManager.getCookie("https://bkjw.cuc.edu.cn/dtjwapp/"),
                    "bkjw.cuc.edu.cn",
                )
                store.importFromWebViewHeader(
                    cookieManager.getCookie("https://bkjw.cuc.edu.cn/dtjwapp/sys/wdkb/*default/index.do"),
                    "bkjw.cuc.edu.cn",
                )
                store.importFromWebViewHeader(
                    cookieManager.getCookie("https://courses.cuc.edu.cn/user/index"),
                    "courses.cuc.edu.cn",
                )
                store.flushSafely()
            }

            val ssoOk = store.hasSsoToken()
            val bkjwOk = store.hasDomainCookies("bkjw.cuc.edu.cn")
            if (!ssoOk || !bkjwOk) {
                exportStarted = false
                _uiState.value = UiState.Error(
                    appString(R.string.ui_login_007),
                )
                return@launch
            }

            // 清理旧客户端会话缓存，确保使用新导入的 Cookie
            AppGraph.bkjwClient.clearSessionCache()
            AppGraph.lmsClient.clearSessionCache()
            AppGraph.cardClient.clearSessionCache()
            AppGraph.portalClient.clearSessionCache()
            AppGraph.identityQrCodeClient.clearSessionCache()
            AppGraph.classroomClient.clearSessionCache()
            AppGraph.librarySeatClient.clearSessionCache()
            AppGraph.librarySpaceClient.clearSessionCache()
            AppGraph.activityClient.clearSessionCache()
            AppGraph.activityRepository.clearAll()

            _uiState.value = UiState.Working(appString(R.string.ui_login_008))
            val report = runCatching { AppGraph.syncCoordinator.fullSync(activityContext) }
            if (report.isFailure) {
                val error = report.exceptionOrNull()
                exportStarted = false
                _uiState.value = UiState.Error(appString(R.string.ui_home_040, error?.message ?: appString(R.string.ui_academic_051)))
                return@launch
            }

            val syncResult = report.getOrThrow()
            if (!syncResult.timetableOk && syncResult.bkjwError is UpstreamException.SessionExpired) {
                exportStarted = false
                renewMode = false
                _isRenewMode.value = false
                hopSent = false
                store.clearDomain("bkjw.cuc.edu.cn")
                store.clearDomain("sso.cuc.edu.cn")
                store.flushSafely()
                reloadSeq += 1
                _reloadRequest.value = reloadSeq to CasEndpoints.CAS_LOGIN_URL
                _uiState.value = UiState.Error(appString(R.string.ui_login_009))
                return@launch
            }

            withContext(Dispatchers.IO) { clearWebViewCookies() }
            renewMode = false
            _isRenewMode.value = false
            _uiState.value = UiState.Success(syncResult)
        }
    }

    private fun injectCookiesIntoWebView(store: CookieStore) {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        for (domain in CookieStore.DOMAINS) {
            for (cookie in store.cookiesForDomain(domain)) {
                val targetUrl = "https://$domain${cookie.path}"
                val header = "${cookie.name}=${cookie.value}; Path=${cookie.path}"
                cookieManager.setCookie(targetUrl, header)
            }
        }
        cookieManager.flush()
    }

    private fun clearWebViewCookies() {
        runCatching {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies(null)
            cookieManager.removeSessionCookies(null)
            cookieManager.flush()
        }
    }

    override fun onCleared() {
        hopFallbackJob?.cancel()
    }

    companion object {
        private const val BKJW_SHELL_URL =
            "https://bkjw.cuc.edu.cn/dtjwapp/sys/wdkb/*default/index.do"
        private const val HOP_FALLBACK_MILLIS = 20_000L
    }
}
