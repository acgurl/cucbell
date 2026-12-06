package com.acgurl.cucbell.ui.campus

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

enum class InetTab(val label: String) {
    OVERVIEW("概览"),
    DETAIL_LOGS("上网明细"),
    AUTH_LOGS("认证日志"),
    PAY_LOGS("缴费记录"),
}

/**
 * 校园网流量查询 ViewModel：
 * - 未登录态：拉取 CSRF / RSA 公钥 / 图形验证码，支持账密 + 记住密码 + 按需验证码/短信验证登录；
 * - 已登录或已保存凭据态：查询遇会话失效时优先静默续期，若需图形/短信验证则弹出快捷续期弹窗并在通过后自动重试。
 */
class InetViewModel(application: Application) : AndroidViewModel(application) {

    data class QuickReauthState(
        val challenge: InetClient.InetLoginChallenge,
        val savedUsername: String,
        val captchaBitmap: Bitmap?,
        val loadingCaptcha: Boolean = false,
        val submitting: Boolean = false,
        val errorMessage: String? = null,
    )

    data class InetUiState(
        val loggedIn: Boolean = false,
        val hasSavedCredentials: Boolean = false,
        val savedUsername: String? = null,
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
        val authLogs: List<InetAuthLogItem> = emptyList(),
        val authPage: Int = 1,
        val authTotalPages: Int = 0,
        val authTotal: Int = 0,
        val macAuth: InetMacAuthData? = null,
        val suspension: InetSuspensionData? = null,
        val loadingAccount: Boolean = false,
        val refreshing: Boolean = false,
        val loadingLogs: Boolean = false,
        val loadingMoreLogs: Boolean = false,
        val loadingChallenge: Boolean = false,
        val submittingLogin: Boolean = false,
        val challengeCaptchaRequired: Boolean = true,
        val forceFullLogin: Boolean = false,
        val captchaBitmap: Bitmap? = null,
        val smsRequired: InetClient.InetLoginOutcome.SmsRequired? = null,
        val quickReauth: QuickReauthState? = null,
        val errorMessage: String? = null,
        val casNeedsRenew: Boolean = false,
    )

    private sealed interface PendingInetAction {
        data object RefreshAll : PendingInetAction
        data class LoadDetailLogs(val page: Int, val append: Boolean) : PendingInetAction
        data class LoadPayLogs(val page: Int, val append: Boolean) : PendingInetAction
        data class LoadAuthLogs(val page: Int, val append: Boolean) : PendingInetAction
        data object LoadAccountPages : PendingInetAction
    }

    private val repo = AppGraph.campusRepository
    private val profileDao = AppGraph.database.studentProfileDao()

    private val activeTabState = MutableStateFlow(InetTab.OVERVIEW)
    private val detailSnapState = MutableStateFlow(DetailLogSnapshot())
    private val paySnapState = MutableStateFlow(PayLogSnapshot())
    private val authSnapState = MutableStateFlow(AuthLogSnapshot())
    private val accountPagesState = MutableStateFlow(AccountPagesSnapshot())
    private val loadingFlagsState = MutableStateFlow(LoadingFlags())
    private val loginState = MutableStateFlow(LoginRuntimeState())
    private val quickReauthState = MutableStateFlow<QuickReauthState?>(null)
    private val forceFullLoginState = MutableStateFlow(false)
    private val errorState = MutableStateFlow<Pair<String?, Boolean>>(null to false)

    private var currentChallenge: InetClient.InetLoginChallenge? = null
    private var pendingAction: PendingInetAction? = null
    private var pendingSmsPassword: String? = null
    private var pendingSmsRemember: Boolean = false
    private var pendingSmsFromQuickReauth: Boolean = false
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

    private data class AuthLogSnapshot(
        val items: List<InetAuthLogItem> = emptyList(),
        val page: Int = 1,
        val totalPages: Int = 0,
        val total: Int = 0,
    )

    private data class AccountPagesSnapshot(
        val macAuth: InetMacAuthData? = null,
        val suspension: InetSuspensionData? = null,
        val loading: Boolean = false,
    )

    private data class LoadingFlags(
        val refreshing: Boolean = false,
        val loadingLogs: Boolean = false,
        val loadingMoreLogs: Boolean = false,
    )

    private data class LoginRuntimeState(
        val loadingChallenge: Boolean = false,
        val submittingLogin: Boolean = false,
        val challengeCaptchaRequired: Boolean = true,
        val captchaBitmap: Bitmap? = null,
        val smsRequired: InetClient.InetLoginOutcome.SmsRequired? = null,
    )

    private data class LogsCombined(
        val tab: InetTab,
        val detail: DetailLogSnapshot,
        val pay: PayLogSnapshot,
        val auth: AuthLogSnapshot,
        val accountPages: AccountPagesSnapshot,
        val flags: LoadingFlags,
    )

    private data class AuthUiBundle(
        val credSaved: com.acgurl.cucbell.net.InetCredentialStore.SavedState,
        val login: LoginRuntimeState,
        val quickReauth: QuickReauthState?,
        val forceFullLogin: Boolean,
        val err: Pair<String?, Boolean>,
    )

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
            errorState.value = "登录参数未就绪，请点击验证码刷新" to false
            startLoginChallenge()
            return
        }
        if (username.isBlank() || password.isBlank() || (challenge.captchaRequired && verifyCode.isBlank())) {
            errorState.value = if (challenge.captchaRequired) {
                "请填写学工号、密码与图形验证码" to false
            } else {
                "请填写学工号与密码" to false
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
                errorState.value = (err.message ?: "校园网登录失败") to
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
            quickReauthState.value = quick.copy(errorMessage = "请输入图形验证码")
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
                    errorState.value = (err.message ?: "统一认证已过期，请续期") to true
                } else {
                    // 提交失败后旧验证码与 CSRF 都可能已失效，直接换一整套新挑战（登录页 + 验证码）
                    quickReauthState.value = quick.copy(
                        submitting = false,
                        errorMessage = err.message ?: "验证失败，请重试",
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
                        errorState.value = (err.message ?: "统一认证已过期，请续期") to true
                    } else {
                        quickReauthState.value = current.copy(
                            loadingCaptcha = false,
                            errorMessage = current.errorMessage ?: err.message ?: "验证码刷新失败",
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
            errorState.value = "请输入短信验证码" to false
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
                    errorState.value = (err.message ?: "短信验证失败") to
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
                .onFailure { err ->
                    handleInetFailure(err, PendingInetAction.LoadDetailLogs(page, append))
                }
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
                .onFailure { err ->
                    handleInetFailure(err, PendingInetAction.LoadPayLogs(page, append))
                }
            loadingFlagsState.value = loadingFlagsState.value.copy(loadingLogs = false, loadingMoreLogs = false)
        }
    }

    private fun loadAuthLogs(page: Int, append: Boolean) {
        logsJob?.cancel()
        logsJob = viewModelScope.launch {
            loadingFlagsState.value = if (append) {
                loadingFlagsState.value.copy(loadingMoreLogs = true)
            } else {
                loadingFlagsState.value.copy(loadingLogs = true)
            }
            runCatching { repo.loadInetAuthLogs(page = page, pageSize = 15) }
                .onSuccess { res ->
                    val merged = if (append) authSnapState.value.items + res.items else res.items
                    authSnapState.value = AuthLogSnapshot(
                        items = merged,
                        page = res.page,
                        totalPages = res.totalPages,
                        total = res.total,
                    )
                }
                .onFailure { err ->
                    handleInetFailure(err, PendingInetAction.LoadAuthLogs(page, append))
                }
            loadingFlagsState.value = loadingFlagsState.value.copy(loadingLogs = false, loadingMoreLogs = false)
        }
    }

    /** 无感知认证与报停两个只读页面；各自失败互不影响，失败原因直接提示。 */
    private fun loadAccountPages() {
        if (accountPagesState.value.loading) return
        viewModelScope.launch {
            accountPagesState.value = accountPagesState.value.copy(loading = true)
            val macAuth = runCatching { repo.loadInetMacAuth() }
            val suspension = runCatching { repo.loadInetSuspension() }
            val firstErr = macAuth.exceptionOrNull() ?: suspension.exceptionOrNull()
            if (firstErr is UpstreamException.InetAuthRequired ||
                firstErr is UpstreamException.InetReauthRequired ||
                firstErr is UpstreamException.InetAutoLoginFailed ||
                firstErr is UpstreamException.SessionExpired
            ) {
                accountPagesState.value = accountPagesState.value.copy(loading = false)
                handleInetFailure(firstErr, PendingInetAction.LoadAccountPages)
                return@launch
            }
            accountPagesState.value = AccountPagesSnapshot(
                macAuth = macAuth.getOrNull(),
                suspension = suspension.getOrNull(),
                loading = false,
            )
            val errMsg = listOfNotNull(
                macAuth.exceptionOrNull()?.let { "无感知认证：" + (it.message ?: "加载失败") },
                suspension.exceptionOrNull()?.let { "报停状态：" + (it.message ?: "加载失败") },
            )
            if (errMsg.isNotEmpty()) {
                errorState.value = errMsg.joinToString("；") to false
            }
        }
    }

    private fun retryPendingActionOrRefresh() {
        val action = pendingAction ?: PendingInetAction.RefreshAll
        pendingAction = null
        when (action) {
            PendingInetAction.RefreshAll -> refreshAll()
            is PendingInetAction.LoadDetailLogs -> loadDetailLogs(action.page, action.append)
            is PendingInetAction.LoadPayLogs -> loadPayLogs(action.page, action.append)
            is PendingInetAction.LoadAuthLogs -> loadAuthLogs(action.page, action.append)
            PendingInetAction.LoadAccountPages -> loadAccountPages()
        }
    }

    private fun handleInetFailure(err: Throwable, retryAction: PendingInetAction) {
        when (err) {
            is UpstreamException.InetReauthRequired -> {
                pendingAction = retryAction
                val sms = err.smsPending
                if (sms != null) {
                    currentChallenge = err.challenge
                    clearPendingSmsSecrets()
                    pendingSmsFromQuickReauth = true
                    quickReauthState.value = null
                    loginState.value = loginState.value.copy(
                        submittingLogin = false,
                        smsRequired = sms,
                    )
                } else {
                    quickReauthState.value = QuickReauthState(
                        challenge = err.challenge,
                        savedUsername = err.savedUsername,
                        captchaBitmap = decodeCaptchaOrNull(err.challenge.captchaBytes),
                    )
                }
            }
            is UpstreamException.InetAutoLoginFailed -> {
                pendingAction = null
                quickReauthState.value = null
                forceFullLoginState.value = true
                errorState.value = "${err.message ?: "自动续期失败"}（如已修改密码请重新登录）" to false
                startLoginChallenge()
            }
            is UpstreamException.InetAuthRequired -> {
                pendingAction = null
                quickReauthState.value = null
                forceFullLoginState.value = true
                errorState.value = (err.message ?: "校园网会话已过期，请重新登录") to false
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

    private fun clearPendingSmsSecrets() {
        pendingSmsPassword = null
        pendingSmsRemember = false
        pendingSmsFromQuickReauth = false
    }

    private fun decodeCaptchaOrNull(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }
}
