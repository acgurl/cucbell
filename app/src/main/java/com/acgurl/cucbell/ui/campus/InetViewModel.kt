package com.acgurl.cucbell.ui.campus

import com.acgurl.cucbell.sync.*

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.InetClient
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.InetAuthLogItem
import com.acgurl.cucbell.parsing.InetCenterData
import com.acgurl.cucbell.parsing.InetDetailLogItem
import com.acgurl.cucbell.parsing.InetHomeData
import com.acgurl.cucbell.parsing.InetMacAuthData
import com.acgurl.cucbell.parsing.InetPackagesSummary
import com.acgurl.cucbell.parsing.InetPayLogItem
import com.acgurl.cucbell.parsing.InetSuspensionData
import com.acgurl.cucbell.sync.CampusRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

/**
 * 校园网流量查询 ViewModel：
 * - 未登录态：拉取 CSRF / RSA 公钥 / 图形验证码，支持账密 + 记住密码 + 按需验证码/短信验证登录；
 * - 已登录或已保存凭据态：查询遇会话失效时优先静默续期，若需图形/短信验证则弹出快捷续期弹窗并在通过后自动重试。
 */
class InetViewModel(application: Application) : AndroidViewModel(application) {

    internal val repo = AppGraph.campusRepository
    internal val profileDao = AppGraph.database.studentProfileDao()

    internal val activeTabState = MutableStateFlow(InetTab.OVERVIEW)
    internal val detailSnapState = MutableStateFlow(DetailLogSnapshot())
    internal val paySnapState = MutableStateFlow(PayLogSnapshot())
    internal val authSnapState = MutableStateFlow(AuthLogSnapshot())
    internal val accountPagesState = MutableStateFlow(AccountPagesSnapshot())
    internal val loadingFlagsState = MutableStateFlow(LoadingFlags())
    internal val loginState = MutableStateFlow(LoginRuntimeState())
    internal val quickReauthState = MutableStateFlow<QuickReauthState?>(null)
    internal val forceFullLoginState = MutableStateFlow(false)
    internal val errorState = MutableStateFlow<Pair<String?, Boolean>>(null to false)

    internal var currentChallenge: InetClient.InetLoginChallenge? = null
    internal var pendingAction: PendingInetAction? = null
    internal var pendingSmsPassword: String? = null
    internal var pendingSmsRemember: Boolean = false
    internal var pendingSmsFromQuickReauth: Boolean = false
    internal var logsJob: Job? = null

    // kotlinx.coroutines 的 combine 最多 5 路，所以把 6 个状态拆成两层
    private val logPagesFlow = combine(
        detailSnapState,
        paySnapState,
        authSnapState,
        accountPagesState,
        loadingFlagsState,
    ) { detail, pay, auth, accountPages, flags ->
        LogsCombined(InetTab.OVERVIEW, detail, pay, auth, accountPages, flags)
    }

    private val logsCombinedFlow = combine(
        activeTabState,
        logPagesFlow,
    ) { tab, logs ->
        logs.copy(tab = tab)
    }

    private val authBundleFlow = combine(
        repo.inetCredentialState,
        loginState,
        quickReauthState,
        forceFullLoginState,
        errorState,
    ) { credSaved, login, quickReauth, forceFullLogin, err ->
        AuthUiBundle(credSaved, login, quickReauth, forceFullLogin, err)
    }

    val uiState: StateFlow<InetUiState> = combine(
        repo.snapshot,
        profileDao.observeProfile(),
        logsCombinedFlow,
        authBundleFlow,
    ) { snap, profile, logs, auth ->
        val (errMsg, errRenew) = auth.err
        InetUiState(
            loggedIn = snap.inetLoggedIn,
            hasSavedCredentials = auth.credSaved.hasCredentials,
            savedUsername = auth.credSaved.username,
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
            authLogs = logs.auth.items,
            authPage = logs.auth.page,
            authTotalPages = logs.auth.totalPages,
            authTotal = logs.auth.total,
            macAuth = logs.accountPages.macAuth,
            suspension = logs.accountPages.suspension,
            loadingAccount = logs.accountPages.loading,
            refreshing = logs.flags.refreshing,
            loadingLogs = logs.flags.loadingLogs,
            loadingMoreLogs = logs.flags.loadingMoreLogs,
            loadingChallenge = auth.login.loadingChallenge,
            submittingLogin = auth.login.submittingLogin,
            challengeCaptchaRequired = auth.login.challengeCaptchaRequired,
            forceFullLogin = auth.forceFullLogin,
            captchaBitmap = auth.login.captchaBitmap,
            smsRequired = auth.login.smsRequired,
            quickReauth = auth.quickReauth,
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
            if (repo.snapshot.value.inetLoggedIn || repo.hasSavedInetCredentials()) {
                refreshAll()
            } else {
                startLoginChallenge()
            }
        }
    }

    override fun onCleared() {
        clearPendingSmsSecrets()
        super.onCleared()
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
                    val bmp = decodeCaptchaOrNull(challenge.captchaBytes)
                    loginState.value = loginState.value.copy(
                        loadingChallenge = false,
                        challengeCaptchaRequired = challenge.captchaRequired,
                        captchaBitmap = bmp,
                    )
                }
                .onFailure { err ->
                    loginState.value = loginState.value.copy(loadingChallenge = false)
                    errorState.value = (err.message ?: appString(R.string.ui_inet_058)) to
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
        if (!challenge.captchaRequired) return
        viewModelScope.launch {
            runCatching { repo.refreshInetCaptcha(challenge) }
                .onSuccess { bytes ->
                    val bmp = decodeCaptchaOrNull(bytes)
                    loginState.value = loginState.value.copy(captchaBitmap = bmp)
                }
                .onFailure {
                    startLoginChallenge()
                }
        }
    }

    fun submitLogin(
        username: String,
        password: String,
        verifyCode: String,
        rememberPassword: Boolean,
    ) {
        val challenge = currentChallenge
        if (challenge == null) {
            errorState.value = appString(R.string.ui_inet_059) to false
            startLoginChallenge()
            return
        }
        if (username.isBlank() || password.isBlank() || (challenge.captchaRequired && verifyCode.isBlank())) {
            errorState.value = if (challenge.captchaRequired) {
                appString(R.string.ui_inet_060) to false
            } else {
                appString(R.string.ui_inet_061) to false
            }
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
                    rememberPassword = rememberPassword,
                )
            }.onSuccess { outcome ->
                when (outcome) {
                    is InetClient.InetLoginOutcome.Success -> {
                        clearPendingSmsSecrets()
                        loginState.value = LoginRuntimeState()
                        forceFullLoginState.value = false
                        currentChallenge = null
                        activeTabState.value = InetTab.OVERVIEW
                    }
                    is InetClient.InetLoginOutcome.SmsRequired -> {
                        pendingSmsPassword = password
                        pendingSmsRemember = rememberPassword
                        pendingSmsFromQuickReauth = false
                        loginState.value = loginState.value.copy(
                            submittingLogin = false,
                            smsRequired = outcome,
                        )
                    }
                }
            }.onFailure { err ->
                loginState.value = loginState.value.copy(submittingLogin = false)
                errorState.value = (err.message ?: appString(R.string.ui_inet_062)) to
                    (err is UpstreamException.SessionExpired)
                // 提交失败后旧验证码与 CSRF 都可能已失效：整页重新取挑战（登录页 + 验证码），
                // 只刷验证码会继续带着失效的 CSRF 反复被 400 拒绝
                if (err !is UpstreamException.SessionExpired) {
                    startLoginChallenge()
                }
            }
        }
    }

    fun submitQuickReauthCaptcha(verifyCode: String) {
        val quick = quickReauthState.value ?: return
        val cleanCode = verifyCode.trim()
        if (cleanCode.isEmpty()) {
            quickReauthState.value = quick.copy(errorMessage = appString(R.string.ui_inet_063))
            return
        }
        viewModelScope.launch {
            quickReauthState.value = quick.copy(submitting = true, errorMessage = null)
            runCatching {
                repo.submitInetQuickReauth(
                    challenge = quick.challenge,
                    verifyCode = cleanCode,
                )
            }.onSuccess { outcome ->
                when (outcome) {
                    is InetClient.InetLoginOutcome.Success -> {
                        quickReauthState.value = null
                        forceFullLoginState.value = false
                        errorState.value = null to false
                        retryPendingActionOrRefresh()
                    }
                    is InetClient.InetLoginOutcome.SmsRequired -> {
                        currentChallenge = quick.challenge
                        quickReauthState.value = null
                        clearPendingSmsSecrets()
                        pendingSmsFromQuickReauth = true
                        loginState.value = loginState.value.copy(
                            submittingLogin = false,
                            smsRequired = outcome,
                        )
                    }
                }
            }.onFailure { err ->
                if (err is UpstreamException.SessionExpired) {
                    quickReauthState.value = null
                    errorState.value = (err.message ?: appString(R.string.ui_inet_064)) to true
                } else {
                    // 提交失败后旧验证码与 CSRF 都可能已失效，直接换一整套新挑战（登录页 + 验证码）
                    quickReauthState.value = quick.copy(
                        submitting = false,
                        errorMessage = err.message ?: appString(R.string.ui_inet_065),
                    )
                    restartQuickReauthChallenge()
                }
            }
        }
    }

    fun refreshQuickReauthCaptcha() {
        val quick = quickReauthState.value ?: return
        if (quick.loadingCaptcha) return
        viewModelScope.launch {
            quickReauthState.value = quick.copy(loadingCaptcha = true)
            runCatching { repo.refreshInetCaptcha(quick.challenge) }
                .onSuccess { bytes ->
                    val current = quickReauthState.value ?: return@onSuccess
                    quickReauthState.value = current.copy(
                        loadingCaptcha = false,
                        captchaBitmap = decodeCaptchaOrNull(bytes),
                    )
                }
                .onFailure {
                    restartQuickReauthChallenge()
                }
        }
    }

    /** 重新拉取登录页与验证码：CSRF 令牌与验证码一起换新，失败时保留原提示。 */
    private fun restartQuickReauthChallenge() {
        val quick = quickReauthState.value ?: return
        if (quick.loadingCaptcha) return
        viewModelScope.launch {
            quickReauthState.value = quick.copy(loadingCaptcha = true)
            runCatching { repo.startInetLoginChallenge() }
                .onSuccess { freshChallenge ->
                    val current = quickReauthState.value ?: return@onSuccess
                    quickReauthState.value = current.copy(
                        challenge = freshChallenge,
                        loadingCaptcha = false,
                        captchaBitmap = decodeCaptchaOrNull(freshChallenge.captchaBytes),
                    )
                }
                .onFailure { err ->
                    val current = quickReauthState.value ?: return@onFailure
                    if (err is UpstreamException.SessionExpired) {
                        quickReauthState.value = null
                        errorState.value = (err.message ?: appString(R.string.ui_inet_064)) to true
                    } else {
                        quickReauthState.value = current.copy(
                            loadingCaptcha = false,
                            errorMessage = current.errorMessage ?: err.message ?: appString(R.string.ui_inet_066),
                        )
                    }
                }
        }
    }

    fun dismissQuickReauth() {
        quickReauthState.value = null
        pendingAction = null
    }

    fun switchToFullLoginFromQuickReauth() {
        quickReauthState.value = null
        pendingAction = null
        clearPendingSmsSecrets()
        forceFullLoginState.value = true
        errorState.value = null to false
        startLoginChallenge()
    }

    fun submitSms(smsCode: String) {
        val challenge = currentChallenge ?: return
        val pending = loginState.value.smsRequired ?: return
        if (smsCode.isBlank()) {
            errorState.value = appString(R.string.ui_inet_067) to false
            return
        }
        val fromQuickReauth = pendingSmsFromQuickReauth
        val passwordToSave = pendingSmsPassword
        val savePolicy = when {
            fromQuickReauth -> CampusRepository.InetCredentialSavePolicy.KEEP_EXISTING
            pendingSmsRemember -> CampusRepository.InetCredentialSavePolicy.SAVE
            else -> CampusRepository.InetCredentialSavePolicy.CLEAR
        }
        viewModelScope.launch {
            loginState.value = loginState.value.copy(submittingLogin = true)
            errorState.value = null to false
            runCatching {
                repo.submitInetSms(
                    challenge = challenge,
                    pending = pending,
                    smsCode = smsCode,
                    passwordToRemember = passwordToSave,
                    savePolicy = savePolicy,
                    refreshAfterLogin = !fromQuickReauth,
                )
            }
                .onSuccess {
                    clearPendingSmsSecrets()
                    loginState.value = LoginRuntimeState()
                    forceFullLoginState.value = false
                    currentChallenge = null
                    if (fromQuickReauth) {
                        retryPendingActionOrRefresh()
                    } else {
                        activeTabState.value = InetTab.OVERVIEW
                    }
                }
                .onFailure { err ->
                    loginState.value = loginState.value.copy(submittingLogin = false)
                    errorState.value = (err.message ?: appString(R.string.ui_inet_068)) to
                        (err is UpstreamException.SessionExpired)
                }
        }
    }

    fun cancelSms() {
        clearPendingSmsSecrets()
        pendingAction = null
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
            InetTab.AUTH_LOGS -> if (authSnapState.value.items.isEmpty()) {
                loadAuthLogs(page = 1, append = false)
            }
        }
        if (tab == InetTab.OVERVIEW &&
            accountPagesState.value.macAuth == null &&
            accountPagesState.value.suspension == null &&
            !accountPagesState.value.loading
        ) {
            loadAccountPages()
        }
    }

    fun refreshAll() {
        viewModelScope.launch {
            loadingFlagsState.value = loadingFlagsState.value.copy(refreshing = true)
            errorState.value = null to false
            runCatching { repo.refreshInet() }
                .onSuccess {
                    forceFullLoginState.value = false
                    when (activeTabState.value) {
                        InetTab.DETAIL_LOGS -> loadDetailLogs(page = 1, append = false)
                        InetTab.PAY_LOGS -> loadPayLogs(page = 1, append = false)
                        InetTab.AUTH_LOGS -> loadAuthLogs(page = 1, append = false)
                        InetTab.OVERVIEW -> Unit
                    }
                    if (activeTabState.value == InetTab.OVERVIEW) {
                        loadAccountPages()
                    }
                }
                .onFailure { err ->
                    handleInetFailure(err, PendingInetAction.RefreshAll)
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
            InetTab.AUTH_LOGS -> {
                val cur = authSnapState.value
                if (cur.page < cur.totalPages) {
                    loadAuthLogs(page = cur.page + 1, append = true)
                }
            }
            InetTab.OVERVIEW -> Unit
        }
    }

    fun logoutInet() {
        viewModelScope.launch {
            clearPendingSmsSecrets()
            pendingAction = null
            quickReauthState.value = null
            forceFullLoginState.value = false
            repo.logoutInet()
            detailSnapState.value = DetailLogSnapshot()
            paySnapState.value = PayLogSnapshot()
            authSnapState.value = AuthLogSnapshot()
            accountPagesState.value = AccountPagesSnapshot()
            activeTabState.value = InetTab.OVERVIEW
            startLoginChallenge()
        }
    }

    fun clearError() {
        errorState.value = null to false
    }

    fun onWebLoginReturned() {
        forceFullLoginState.value = false
        quickReauthState.value = null
        errorState.value = null to false
    }
}
