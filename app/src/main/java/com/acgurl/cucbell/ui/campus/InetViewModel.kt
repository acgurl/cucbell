package com.acgurl.cucbell.ui.campus

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.InetClient
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.InetCenterData
import com.acgurl.cucbell.parsing.InetDetailLogItem
import com.acgurl.cucbell.parsing.InetHomeData
import com.acgurl.cucbell.parsing.InetPackagesSummary
import com.acgurl.cucbell.parsing.InetPayLogItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class InetTab(val label: String) {
    OVERVIEW("概览"),
    DETAIL_LOGS("上网明细"),
    PAY_LOGS("缴费记录"),
}

/**
 * 校园网流量查询 ViewModel：
 * - 未登录态：拉取 CSRF / RSA 公钥 / 图形验证码，支持账密 + 验证码 + 按需短信验证登录；
 * - 已登录态：展示 /home 总可用流量、流量包与在线设备，按需分页加载 /log/detail 与 /log/pay。
 */
class InetViewModel(application: Application) : AndroidViewModel(application) {

    data class InetUiState(
        val loggedIn: Boolean = false,
        val defaultUsername: String = "",
        val home: InetHomeData? = null,
        val center: InetCenterData? = null,
        val packages: InetPackagesSummary? = null,
        val updatedAt: Long? = null,
        val activeTab: InetTab = InetTab.OVERVIEW,
        val detailLogs: List<InetDetailLogItem> = emptyList(),
        val detailPage: Int = 1,
        val detailTotalPages: Int = 0,
        val detailTotal: Int = 0,
        val payLogs: List<InetPayLogItem> = emptyList(),
        val payPage: Int = 1,
        val payTotalPages: Int = 0,
        val payTotal: Int = 0,
        val refreshing: Boolean = false,
        val loadingLogs: Boolean = false,
        val loadingMoreLogs: Boolean = false,
        val loadingChallenge: Boolean = false,
        val submittingLogin: Boolean = false,
        val captchaBitmap: Bitmap? = null,
        val smsRequired: InetClient.InetLoginOutcome.SmsRequired? = null,
        val errorMessage: String? = null,
        val casNeedsRenew: Boolean = false,
    )

    private val repo = AppGraph.campusRepository
    private val profileDao = AppGraph.database.studentProfileDao()

    private val activeTabState = MutableStateFlow(InetTab.OVERVIEW)
    private val detailSnapState = MutableStateFlow(DetailLogSnapshot())
    private val paySnapState = MutableStateFlow(PayLogSnapshot())
    private val loadingFlagsState = MutableStateFlow(LoadingFlags())
    private val loginState = MutableStateFlow(LoginRuntimeState())
    private val errorState = MutableStateFlow<Pair<String?, Boolean>>(null to false)

    private var currentChallenge: InetClient.InetLoginChallenge? = null
    private var logsJob: Job? = null

    private data class DetailLogSnapshot(
        val items: List<InetDetailLogItem> = emptyList(),
        val page: Int = 1,
        val totalPages: Int = 0,
        val total: Int = 0,
    )

    private data class PayLogSnapshot(
        val items: List<InetPayLogItem> = emptyList(),
        val page: Int = 1,
        val totalPages: Int = 0,
        val total: Int = 0,
    )

    private data class LoadingFlags(
        val refreshing: Boolean = false,
        val loadingLogs: Boolean = false,
        val loadingMoreLogs: Boolean = false,
    )

    private data class LoginRuntimeState(
        val loadingChallenge: Boolean = false,
        val submittingLogin: Boolean = false,
        val captchaBitmap: Bitmap? = null,
        val smsRequired: InetClient.InetLoginOutcome.SmsRequired? = null,
    )

    private val logsCombinedFlow = combine(
        activeTabState,
        detailSnapState,
        paySnapState,
        loadingFlagsState,
    ) { tab, detail, pay, flags ->
        LogsCombined(tab, detail, pay, flags)
    }

    private data class LogsCombined(
        val tab: InetTab,
        val detail: DetailLogSnapshot,
        val pay: PayLogSnapshot,
        val flags: LoadingFlags,
    )

    val uiState: StateFlow<InetUiState> = combine(
        repo.snapshot,
        profileDao.observeProfile(),
        logsCombinedFlow,
        loginState,
        errorState,
    ) { snap, profile, logs, login, (errMsg, errRenew) ->
        InetUiState(
            loggedIn = snap.inetLoggedIn,
            defaultUsername = profile?.xh.orEmpty(),
            home = snap.inetHome,
            center = snap.inetCenter,
            packages = snap.inetPackages,
            updatedAt = snap.inetUpdatedAt,
            activeTab = logs.tab,
            detailLogs = logs.detail.items,
            detailPage = logs.detail.page,
            detailTotalPages = logs.detail.totalPages,
            detailTotal = logs.detail.total,
            payLogs = logs.pay.items,
            payPage = logs.pay.page,
            payTotalPages = logs.pay.totalPages,
            payTotal = logs.pay.total,
            refreshing = logs.flags.refreshing,
            loadingLogs = logs.flags.loadingLogs,
            loadingMoreLogs = logs.flags.loadingMoreLogs,
            loadingChallenge = login.loadingChallenge,
            submittingLogin = login.submittingLogin,
            captchaBitmap = login.captchaBitmap,
            smsRequired = login.smsRequired,
            errorMessage = errMsg,
            casNeedsRenew = errRenew || snap.casNeedsRenew,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = InetUiState(),
    )

    init {
        viewModelScope.launch {
            repo.ensureLoaded()
            if (repo.snapshot.value.inetLoggedIn) {
                refreshAll()
            } else {
                startLoginChallenge()
            }
        }
    }

    fun startLoginChallenge() {
        if (loginState.value.loadingChallenge) return
        viewModelScope.launch {
            loginState.value = loginState.value.copy(
                loadingChallenge = true,
                smsRequired = null,
            )
            errorState.value = null to false
            runCatching { repo.startInetLoginChallenge() }
                .onSuccess { challenge ->
                    currentChallenge = challenge
                    val bmp = BitmapFactory.decodeByteArray(
                        challenge.captchaBytes,
                        0,
                        challenge.captchaBytes.size,
                    )
                    loginState.value = loginState.value.copy(
                        loadingChallenge = false,
                        captchaBitmap = bmp,
                    )
                }
                .onFailure { err ->
                    loginState.value = loginState.value.copy(loadingChallenge = false)
                    errorState.value = (err.message ?: "无法加载校园网登录页") to
                        (err is UpstreamException.SessionExpired)
                }
        }
    }

    fun refreshCaptcha() {
        val challenge = currentChallenge
        if (challenge == null) {
            startLoginChallenge()
            return
        }
        viewModelScope.launch {
            runCatching { repo.refreshInetCaptcha(challenge) }
                .onSuccess { bytes ->
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    loginState.value = loginState.value.copy(captchaBitmap = bmp)
                }
                .onFailure {
                    startLoginChallenge()
                }
        }
    }

    fun submitLogin(username: String, password: String, verifyCode: String) {
        val challenge = currentChallenge
        if (challenge == null) {
            errorState.value = "登录参数未就绪，请点击验证码刷新" to false
            startLoginChallenge()
            return
        }
        if (username.isBlank() || password.isBlank() || verifyCode.isBlank()) {
            errorState.value = "请填写学工号、密码与图形验证码" to false
            return
        }
        viewModelScope.launch {
            loginState.value = loginState.value.copy(submittingLogin = true)
            errorState.value = null to false
            runCatching {
                repo.submitInetCredentials(
                    challenge = challenge,
                    username = username,
                    password = password,
                    verifyCode = verifyCode,
                )
            }.onSuccess { outcome ->
                when (outcome) {
                    is InetClient.InetLoginOutcome.Success -> {
                        loginState.value = LoginRuntimeState()
                        currentChallenge = null
                        activeTabState.value = InetTab.OVERVIEW
                    }
                    is InetClient.InetLoginOutcome.SmsRequired -> {
                        loginState.value = loginState.value.copy(
                            submittingLogin = false,
                            smsRequired = outcome,
                        )
                    }
                }
            }.onFailure { err ->
                loginState.value = loginState.value.copy(submittingLogin = false)
                errorState.value = (err.message ?: "校园网登录失败") to
                    (err is UpstreamException.SessionExpired)
                refreshCaptcha()
            }
        }
    }

    fun submitSms(smsCode: String) {
        val challenge = currentChallenge ?: return
        val pending = loginState.value.smsRequired ?: return
        if (smsCode.isBlank()) {
            errorState.value = "请输入短信验证码" to false
            return
        }
        viewModelScope.launch {
            loginState.value = loginState.value.copy(submittingLogin = true)
            errorState.value = null to false
            runCatching { repo.submitInetSms(challenge, pending, smsCode) }
                .onSuccess {
                    loginState.value = LoginRuntimeState()
                    currentChallenge = null
                    activeTabState.value = InetTab.OVERVIEW
                }
                .onFailure { err ->
                    loginState.value = loginState.value.copy(submittingLogin = false)
                    errorState.value = (err.message ?: "短信验证失败") to
                        (err is UpstreamException.SessionExpired)
                }
        }
    }

    fun cancelSms() {
        loginState.value = loginState.value.copy(smsRequired = null)
    }

    fun selectTab(tab: InetTab) {
        activeTabState.value = tab
        when (tab) {
            InetTab.OVERVIEW -> Unit
            InetTab.DETAIL_LOGS -> if (detailSnapState.value.items.isEmpty()) {
                loadDetailLogs(page = 1, append = false)
            }
            InetTab.PAY_LOGS -> if (paySnapState.value.items.isEmpty()) {
                loadPayLogs(page = 1, append = false)
            }
        }
    }

    fun refreshAll() {
        viewModelScope.launch {
            loadingFlagsState.value = loadingFlagsState.value.copy(refreshing = true)
            errorState.value = null to false
            runCatching { repo.refreshInet() }
                .onSuccess {
                    when (activeTabState.value) {
                        InetTab.DETAIL_LOGS -> loadDetailLogs(page = 1, append = false)
                        InetTab.PAY_LOGS -> loadPayLogs(page = 1, append = false)
                        InetTab.OVERVIEW -> Unit
                    }
                }
                .onFailure { err ->
                    handleInetFailure(err)
                }
            loadingFlagsState.value = loadingFlagsState.value.copy(refreshing = false)
        }
    }

    fun loadMoreLogs() {
        val flags = loadingFlagsState.value
        if (flags.loadingLogs || flags.loadingMoreLogs) return
        when (activeTabState.value) {
            InetTab.DETAIL_LOGS -> {
                val cur = detailSnapState.value
                if (cur.page < cur.totalPages) {
                    loadDetailLogs(page = cur.page + 1, append = true)
                }
            }
            InetTab.PAY_LOGS -> {
                val cur = paySnapState.value
                if (cur.page < cur.totalPages) {
                    loadPayLogs(page = cur.page + 1, append = true)
                }
            }
            InetTab.OVERVIEW -> Unit
        }
    }

    fun logoutInet() {
        viewModelScope.launch {
            repo.logoutInet()
            detailSnapState.value = DetailLogSnapshot()
            paySnapState.value = PayLogSnapshot()
            activeTabState.value = InetTab.OVERVIEW
            startLoginChallenge()
        }
    }

    fun clearError() {
        errorState.value = null to false
    }

    private fun loadDetailLogs(page: Int, append: Boolean) {
        logsJob?.cancel()
        logsJob = viewModelScope.launch {
            loadingFlagsState.value = if (append) {
                loadingFlagsState.value.copy(loadingMoreLogs = true)
            } else {
                loadingFlagsState.value.copy(loadingLogs = true)
            }
            runCatching { repo.loadInetDetailLogs(page = page, pageSize = 15) }
                .onSuccess { res ->
                    val merged = if (append) detailSnapState.value.items + res.items else res.items
                    detailSnapState.value = DetailLogSnapshot(
                        items = merged,
                        page = res.page,
                        totalPages = res.totalPages,
                        total = res.total,
                    )
                }
                .onFailure(::handleInetFailure)
            loadingFlagsState.value = loadingFlagsState.value.copy(loadingLogs = false, loadingMoreLogs = false)
        }
    }

    private fun loadPayLogs(page: Int, append: Boolean) {
        logsJob?.cancel()
        logsJob = viewModelScope.launch {
            loadingFlagsState.value = if (append) {
                loadingFlagsState.value.copy(loadingMoreLogs = true)
            } else {
                loadingFlagsState.value.copy(loadingLogs = true)
            }
            runCatching { repo.loadInetPayLogs(page = page, pageSize = 15) }
                .onSuccess { res ->
                    val merged = if (append) paySnapState.value.items + res.items else res.items
                    paySnapState.value = PayLogSnapshot(
                        items = merged,
                        page = res.page,
                        totalPages = res.totalPages,
                        total = res.total,
                    )
                }
                .onFailure(::handleInetFailure)
            loadingFlagsState.value = loadingFlagsState.value.copy(loadingLogs = false, loadingMoreLogs = false)
        }
    }

    private fun handleInetFailure(err: Throwable) {
        when (err) {
            is UpstreamException.InetAuthRequired -> {
                errorState.value = "校园网会话已过期，请重新登录" to false
                startLoginChallenge()
            }
            is UpstreamException.SessionExpired -> {
                errorState.value = (err.message ?: "统一认证已过期，请续期") to true
            }
            else -> {
                errorState.value = (err.message ?: "校园网请求失败") to false
            }
        }
    }
}
