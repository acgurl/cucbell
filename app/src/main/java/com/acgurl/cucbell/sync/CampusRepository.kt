package com.acgurl.cucbell.sync

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.acgurl.cucbell.net.CardClient
import com.acgurl.cucbell.net.ClassroomClient
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.IdentityQrCodeClient
import com.acgurl.cucbell.net.InetClient
import com.acgurl.cucbell.net.InetCredentialStore
import com.acgurl.cucbell.net.LibraryClient
import com.acgurl.cucbell.net.LibrarySeatClient
import com.acgurl.cucbell.net.MessageClient
import com.acgurl.cucbell.net.PortalClient
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.CardAccount
import com.acgurl.cucbell.parsing.CardBills
import com.acgurl.cucbell.parsing.CardTradeType
import com.acgurl.cucbell.parsing.CardTransaction
import com.acgurl.cucbell.parsing.CardTransactionPage
import com.acgurl.cucbell.parsing.ClassroomBuilding
import com.acgurl.cucbell.parsing.ClassroomCalendar
import com.acgurl.cucbell.parsing.IdentityQrCode
import com.acgurl.cucbell.parsing.IdentityQrInfo
import com.acgurl.cucbell.parsing.InetAuthLogPage
import com.acgurl.cucbell.parsing.InetCenterData
import com.acgurl.cucbell.parsing.InetDetailLogPage
import com.acgurl.cucbell.parsing.InetHomeData
import com.acgurl.cucbell.parsing.InetMacAuthData
import com.acgurl.cucbell.parsing.InetPackagesSummary
import com.acgurl.cucbell.parsing.InetPayLogPage
import com.acgurl.cucbell.parsing.InetSuspensionData
import com.acgurl.cucbell.parsing.LibraryDatabase
import com.acgurl.cucbell.parsing.LibraryDatabaseDetail
import com.acgurl.cucbell.parsing.LibraryNewsPage
import com.acgurl.cucbell.parsing.LibraryOverview
import com.acgurl.cucbell.parsing.LibrarySeatRecords
import com.acgurl.cucbell.parsing.MessageApp
import com.acgurl.cucbell.parsing.MessageDetail
import com.acgurl.cucbell.parsing.MessagePage
import com.acgurl.cucbell.parsing.NoticeColumn
import com.acgurl.cucbell.parsing.NoticeDetail
import com.acgurl.cucbell.parsing.NoticeItem
import com.acgurl.cucbell.parsing.NoticePage
import com.acgurl.cucbell.util.catchingNonCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * 校园卡 / 校园网 / 校园公告统一数据仓库（DataStore JSON 快照 + 内存详情缓存）。
 * 与课表/待办同步链路完全解耦，单模块失败或未登录互不阻塞。
 */
class CampusRepository(
    private val persistence: Persistence,
    private val cookieStore: CookieStore,
    private val inetCredentialStore: InetCredentialStore,
    private val cardClient: CardClient,
    private val inetClient: InetClient,
    private val portalClient: PortalClient,
    private val identityQrCodeClient: IdentityQrCodeClient,
    private val libraryClient: LibraryClient,
    private val classroomClient: ClassroomClient,
    private val librarySeatClient: LibrarySeatClient? = null,
    private val messageClient: MessageClient? = null,
) {

    enum class InetCredentialSavePolicy {
        KEEP_EXISTING,
        SAVE,
        CLEAR,
    }

    interface Persistence {
        suspend fun load(): String?
        suspend fun save(json: String)
    }

    @Serializable
    data class CampusSnapshot(
        val cardAccount: CardAccount? = null,
        val cardBills: CardBills? = null,
        val cardTransactions: List<CardTransaction> = emptyList(),
        val cardUpdatedAt: Long? = null,
        val inetLoggedIn: Boolean = false,
        val inetHome: InetHomeData? = null,
        val inetCenter: InetCenterData? = null,
        val inetPackages: InetPackagesSummary? = null,
        val inetUpdatedAt: Long? = null,
        val noticeColumns: List<NoticeColumn> = emptyList(),
        val latestNotices: List<NoticeItem> = emptyList(),
        val noticesTotal: Int = 0,
        val noticesUpdatedAt: Long? = null,
        val identityQrInfo: IdentityQrInfo? = null,
        val libraryOverview: LibraryOverview? = null,
        val libraryUpdatedAt: Long? = null,
        val classroomBuildings: List<ClassroomBuilding> = emptyList(),
        val casNeedsRenew: Boolean = false,
        val lastError: String? = null,
    ) {
        fun needsCardLedgerBackfill(): Boolean {
            if (cardAccount == null) return false
            val bills = cardBills ?: return true
            if (bills.needsTransactionFallback()) return true
            val totalCount = bills.months.sumOf { it.count ?: 0 }
            return cardTransactions.isEmpty() && (bills.hasNonZeroAmount() || totalCount > 0)
        }
    }

    data class OverviewRefreshReport(
        val cardError: Throwable? = null,
        val inetError: Throwable? = null,
        val noticesError: Throwable? = null,
        val libraryError: Throwable? = null,
    ) {
        val hasCasExpired: Boolean
            get() = cardError is UpstreamException.SessionExpired ||
                inetError is UpstreamException.SessionExpired ||
                noticesError is UpstreamException.SessionExpired

        val errorSummary: String?
            get() {
                val parts = mutableListOf<String>()
                cardError?.let { parts.add("校园卡：${it.message ?: "刷新失败"}") }
                if (inetError != null && inetError !is UpstreamException.InetAuthRequired) {
                    parts.add("校园网：${inetError.message ?: "刷新失败"}")
                }
                noticesError?.let { parts.add("公告：${it.message ?: "刷新失败"}") }
                libraryError?.let { parts.add("图书馆：${it.message ?: "刷新失败"}") }
                return parts.takeIf { it.isNotEmpty() }?.joinToString("；")
            }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val loadMutex = Mutex()
    private val stateMutex = Mutex()
    private val overviewMutex = Mutex()
    private val inetReauthMutex = Mutex()

    @Volatile
    private var inetAuthGeneration: Long = 0L

    @Volatile
    private var loaded = false

    private val _snapshot = MutableStateFlow(CampusSnapshot())
    val snapshot: StateFlow<CampusSnapshot> = _snapshot.asStateFlow()

    val inetCredentialState: StateFlow<InetCredentialStore.SavedState>
        get() = inetCredentialStore.savedState

    private val noticeDetailCache = ConcurrentHashMap<String, NoticeDetail>()

    suspend fun ensureLoaded() {
        inetCredentialStore.ensureLoaded()
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return@withLock
            withContext(Dispatchers.IO) {
                val raw = persistence.load()
                if (!raw.isNullOrBlank()) {
                    runCatching { json.decodeFromString<CampusSnapshot>(raw) }
                        .onSuccess { _snapshot.value = it }
                }
                loaded = true
            }
        }
    }

    suspend fun hasSavedInetCredentials(): Boolean {
        inetCredentialStore.ensureLoaded()
        return inetCredentialStore.hasSavedCredentials()
    }

    suspend fun refreshOverviewIfStale(
        thresholdMillis: Long = DEFAULT_STALE_THRESHOLD_MILLIS,
    ): OverviewRefreshReport? = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        val snap = _snapshot.value
        val now = System.currentTimeMillis()
        val latest = maxOf(snap.cardUpdatedAt ?: 0L, snap.noticesUpdatedAt ?: 0L)
        val libraryFresh = snap.libraryUpdatedAt != null && now - snap.libraryUpdatedAt < thresholdMillis
        val needsBillFallback = snap.needsCardLedgerBackfill()
        // 校园网有独立时间戳：卡/公告都新鲜时不能连带把过期的流量数据判为新鲜
        val inetStale = snap.inetUpdatedAt?.let { now - it >= thresholdMillis }
            ?: (snap.inetLoggedIn || cookieStore.hasDomainCookies(INET_HOST) ||
                inetCredentialStore.hasSavedCredentials())
        if (!needsBillFallback && libraryFresh && !inetStale &&
            latest > 0L && now - latest < thresholdMillis
        ) {
            return@withContext null
        }
        refreshOverview(force = false)
    }

    suspend fun refreshOverview(force: Boolean = true): OverviewRefreshReport =
        withContext(Dispatchers.IO) {
            overviewMutex.withLock {
                ensureLoaded()
                cookieStore.ensureLoaded()
                val hasSso = cookieStore.hasSsoToken()
                if (force && hasSso) {
                    cardClient.clearSessionCache()
                    portalClient.clearSessionCache()
                    identityQrCodeClient.clearSessionCache()
                    classroomClient.clearSessionCache()
                    librarySeatClient?.clearSessionCache()
                }

                val shouldRefreshInet = hasSso && (
                    _snapshot.value.inetLoggedIn ||
                        cookieStore.hasDomainCookies(INET_HOST) ||
                        inetCredentialStore.hasSavedCredentials()
                    )

                val errors = coroutineScope {
                    val cardJob = if (hasSso) {
                        async {
                            catchingNonCancellation { refreshCardInternal(includeBills = true) }
                                .exceptionOrNull()
                        }
                    } else {
                        null
                    }
                    val noticesJob = if (hasSso) {
                        async {
                            catchingNonCancellation { refreshNoticesOverviewInternal() }.exceptionOrNull()
                        }
                    } else {
                        null
                    }
                    val inetJob = if (shouldRefreshInet) {
                        async { catchingNonCancellation { refreshInetInternal() }.exceptionOrNull() }
                    } else {
                        null
                    }
                    val libraryJob = async {
                        catchingNonCancellation { refreshLibraryOverviewInternal() }.exceptionOrNull()
                    }
                    OverviewErrors(
                        card = cardJob?.await(),
                        inet = inetJob?.await(),
                        notices = noticesJob?.await(),
                        library = libraryJob.await(),
                    )
                }

                val report = OverviewRefreshReport(
                    cardError = errors.card,
                    inetError = errors.inet,
                    noticesError = errors.notices,
                    libraryError = errors.library,
                )
                updateSnapshot { current ->
                    current.copy(
                        casNeedsRenew = report.hasCasExpired,
                        lastError = report.errorSummary,
                    )
                }
                runCatching { cookieStore.flush() }
                report
            }
        }

    private data class OverviewErrors(
        val card: Throwable?,
        val inet: Throwable?,
        val notices: Throwable?,
        val library: Throwable?,
    )

    // ---- 校园卡 ----

    suspend fun refreshCard(includeBills: Boolean = true): CardAccount =
        withContext(Dispatchers.IO) {
            ensureLoaded()
            cookieStore.ensureLoaded()
            try {
                refreshCardInternal(includeBills)
            } finally {
                runCatching { cookieStore.flush() }
            }
        }

    private suspend fun refreshCardInternal(includeBills: Boolean): CardAccount {
        return try {
            val account = cardClient.account()
            val accountUpdatedAt = System.currentTimeMillis()
            updateSnapshot { current ->
                current.copy(
                    cardAccount = account,
                    cardUpdatedAt = accountUpdatedAt,
                    casNeedsRenew = false,
                )
            }
            if (includeBills) {
                val ledger = runCatching { cardClient.ledger(6) }
                    .onFailure {
                        if (it is CancellationException) throw it
                        if (it is UpstreamException.SessionExpired) throw it
                    }
                    .getOrNull()
                if (ledger != null) {
                    val ledgerUpdatedAt = System.currentTimeMillis()
                    updateSnapshot { current ->
                        current.copy(
                            cardBills = ledger.bills,
                            cardTransactions = ledger.transactions,
                            cardUpdatedAt = ledgerUpdatedAt,
                            casNeedsRenew = false,
                        )
                    }
                }
            }
            account
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
            }
            throw err
        }
    }

    suspend fun loadCardTransactions(
        from: String,
        to: String,
        type: CardTradeType = CardTradeType.ALL,
        page: Int = 1,
        pageSize: Int = 20,
    ): CardTransactionPage = withContext(Dispatchers.IO) {
        cookieStore.ensureLoaded()
        try {
            cardClient.transactions(from = from, to = to, type = type, page = page, pageSize = pageSize)
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
            }
            throw err
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    // ---- 校园网 ----

    suspend fun refreshInet(): InetHomeData = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            refreshInetInternal(allowAutoLogin = true)
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    private suspend fun <T> executeInetWithAutoRefresh(
        allowAutoLogin: Boolean = true,
        block: suspend () -> T,
    ): T {
        val genBefore = inetAuthGeneration
        return try {
            block()
        } catch (err: UpstreamException.InetAuthRequired) {
            if (!allowAutoLogin) {
                updateSnapshot { it.copy(inetLoggedIn = false) }
                throw err
            }
            val creds = inetCredentialStore.load()
            if (creds == null) {
                updateSnapshot { it.copy(inetLoggedIn = false) }
                throw err
            }

            inetReauthMutex.withLock {
                if (inetAuthGeneration == genBefore) {
                    val outcome = try {
                        inetClient.tryAutoLogin(creds.username, creds.password)
                    } catch (e: UpstreamException.SessionExpired) {
                        updateSnapshot { it.copy(casNeedsRenew = true) }
                        throw e
                    } catch (e: UpstreamException.UpstreamFailure) {
                        updateSnapshot { it.copy(inetLoggedIn = false) }
                        throw UpstreamException.InetAutoLoginFailed(
                            e.message ?: "自动续期失败，请重新登录",
                        )
                    }
                    when (outcome) {
                        is InetClient.AutoLoginResult.Success -> {
                            inetAuthGeneration++
                            runCatching { cookieStore.flush() }
                        }
                        is InetClient.AutoLoginResult.CaptchaRequired -> {
                            updateSnapshot { it.copy(inetLoggedIn = false) }
                            throw UpstreamException.InetReauthRequired(
                                challenge = outcome.challenge,
                                savedUsername = creds.username,
                                smsPending = null,
                                message = outcome.message ?: "校园网会话已过期，请输入图形验证码快速续期",
                            )
                        }
                        is InetClient.AutoLoginResult.SmsRequired -> {
                            updateSnapshot { it.copy(inetLoggedIn = false) }
                            throw UpstreamException.InetReauthRequired(
                                challenge = outcome.challenge,
                                savedUsername = creds.username,
                                smsPending = outcome.pending,
                                message = outcome.pending.message,
                            )
                        }
                    }
                }
            }

            try {
                block()
            } catch (retryErr: UpstreamException.InetAuthRequired) {
                updateSnapshot { it.copy(inetLoggedIn = false) }
                throw retryErr
            }
        } catch (err: UpstreamException.SessionExpired) {
            updateSnapshot { it.copy(casNeedsRenew = true) }
            throw err
        }
    }

    private suspend fun refreshInetInternal(allowAutoLogin: Boolean = true): InetHomeData {
        return executeInetWithAutoRefresh(allowAutoLogin = allowAutoLogin) {
            val home = inetClient.home()
            val center = runCatching { inetClient.center() }
                .onFailure {
                    if (it is UpstreamException.SessionExpired || it is UpstreamException.InetAuthRequired) {
                        throw it
                    }
                }
                .getOrNull()
            val packages = runCatching { inetClient.packages() }
                .onFailure {
                    if (it is UpstreamException.SessionExpired || it is UpstreamException.InetAuthRequired) {
                        throw it
                    }
                }
                .getOrNull()
            val now = System.currentTimeMillis()
            updateSnapshot { current ->
                current.copy(
                    inetLoggedIn = true,
                    inetHome = home,
                    inetCenter = center ?: current.inetCenter,
                    inetPackages = packages ?: current.inetPackages,
                    inetUpdatedAt = now,
                )
            }
            home
        }
    }

    suspend fun startInetLoginChallenge(): InetClient.InetLoginChallenge =
        withContext(Dispatchers.IO) {
            cookieStore.ensureLoaded()
            try {
                inetClient.startLoginChallenge()
            } catch (err: UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
                throw err
            } finally {
                runCatching { cookieStore.flush() }
            }
        }

    suspend fun refreshInetCaptcha(challenge: InetClient.InetLoginChallenge): ByteArray =
        withContext(Dispatchers.IO) {
            cookieStore.ensureLoaded()
            inetClient.refreshCaptcha(challenge)
        }

    suspend fun submitInetCredentials(
        challenge: InetClient.InetLoginChallenge,
        username: String,
        password: String,
        verifyCode: String,
        rememberPassword: Boolean = true,
    ): InetClient.InetLoginOutcome = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            val outcome = inetClient.submitCredentials(challenge, username, password, verifyCode)
            if (outcome is InetClient.InetLoginOutcome.Success) {
                inetAuthGeneration++
                if (rememberPassword) {
                    inetCredentialStore.save(username, password)
                } else {
                    inetCredentialStore.clear()
                }
                refreshInetInternal(allowAutoLogin = false)
            }
            outcome
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    suspend fun submitInetSms(
        challenge: InetClient.InetLoginChallenge,
        pending: InetClient.InetLoginOutcome.SmsRequired,
        smsCode: String,
        passwordToRemember: String? = null,
        savePolicy: InetCredentialSavePolicy = InetCredentialSavePolicy.KEEP_EXISTING,
        refreshAfterLogin: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            inetClient.submitSmsCode(challenge, pending, smsCode)
            inetAuthGeneration++
            when (savePolicy) {
                InetCredentialSavePolicy.SAVE -> if (!passwordToRemember.isNullOrEmpty()) {
                    inetCredentialStore.save(pending.username, passwordToRemember)
                }
                InetCredentialSavePolicy.CLEAR -> inetCredentialStore.clear()
                InetCredentialSavePolicy.KEEP_EXISTING -> Unit
            }
            if (refreshAfterLogin) {
                refreshInetInternal(allowAutoLogin = false)
            } else {
                updateSnapshot { it.copy(inetLoggedIn = true) }
            }
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    suspend fun submitInetQuickReauth(
        challenge: InetClient.InetLoginChallenge,
        verifyCode: String,
    ): InetClient.InetLoginOutcome = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        val creds = inetCredentialStore.load()
            ?: throw UpstreamException.InetAuthRequired("未找到已保存的校园网密码，请重新登录")
        try {
            val outcome = inetClient.submitCredentials(
                challenge = challenge,
                username = creds.username,
                password = creds.password,
                verifyCode = verifyCode,
            )
            if (outcome is InetClient.InetLoginOutcome.Success) {
                inetAuthGeneration++
                cookieStore.flush()
                updateSnapshot { it.copy(inetLoggedIn = true) }
            }
            outcome
        } catch (err: UpstreamException.SessionExpired) {
            updateSnapshot { it.copy(casNeedsRenew = true) }
            throw err
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    suspend fun onInetWebLoginSuccess(): InetHomeData = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            inetAuthGeneration++
            refreshInetInternal(allowAutoLogin = false)
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    suspend fun logoutInet() = withContext(Dispatchers.IO) {
        cookieStore.ensureLoaded()
        cookieStore.clearDomain(INET_HOST)
        cookieStore.flush()
        inetCredentialStore.clear()
        inetAuthGeneration++
        updateSnapshot { current ->
            current.copy(
                inetLoggedIn = false,
                inetHome = null,
                inetCenter = null,
                inetPackages = null,
                inetUpdatedAt = null,
            )
        }
    }

    suspend fun loadInetDetailLogs(page: Int = 1, pageSize: Int = 15): InetDetailLogPage =
        withContext(Dispatchers.IO) {
            ensureLoaded()
            cookieStore.ensureLoaded()
            try {
                executeInetWithAutoRefresh(allowAutoLogin = true) {
                    inetClient.detailLogs(page = page, pageSize = pageSize)
                }
            } finally {
                runCatching { cookieStore.flush() }
            }
        }

    suspend fun loadInetPayLogs(
        page: Int = 1,
        pageSize: Int = 15,
        recordType: String? = null,
    ): InetPayLogPage = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            executeInetWithAutoRefresh(allowAutoLogin = true) {
                inetClient.payLogs(page = page, pageSize = pageSize, recordType = recordType)
            }
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    suspend fun loadInetAuthLogs(page: Int = 1, pageSize: Int = 15): InetAuthLogPage =
        withContext(Dispatchers.IO) {
            ensureLoaded()
            cookieStore.ensureLoaded()
            try {
                executeInetWithAutoRefresh(allowAutoLogin = true) {
                    inetClient.authLogs(page = page, pageSize = pageSize)
                }
            } finally {
                runCatching { cookieStore.flush() }
            }
        }

    suspend fun loadInetMacAuth(): InetMacAuthData = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            executeInetWithAutoRefresh(allowAutoLogin = true) {
                inetClient.macAuth()
            }
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    suspend fun loadInetSuspension(): InetSuspensionData = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            executeInetWithAutoRefresh(allowAutoLogin = true) {
                inetClient.suspension()
            }
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    // ---- 校园公告 ----

    suspend fun refreshNoticesOverview(): NoticePage = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            refreshNoticesOverviewInternal()
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    private suspend fun refreshNoticesOverviewInternal(): NoticePage {
        return try {
            val columns = runCatching { portalClient.noticeColumns() }
                .onFailure { if (it is UpstreamException.SessionExpired) throw it }
                .getOrNull()
            val page = portalClient.notices(columnId = null, page = 1, pageSize = 15)
            val now = System.currentTimeMillis()
            updateSnapshot { current ->
                current.copy(
                    noticeColumns = columns ?: current.noticeColumns,
                    latestNotices = page.items,
                    noticesTotal = page.total,
                    noticesUpdatedAt = now,
                    casNeedsRenew = false,
                )
            }
            page
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
            }
            throw err
        }
    }

    suspend fun loadNoticePage(
        columnId: String? = null,
        page: Int = 1,
        pageSize: Int = 20,
    ): NoticePage = withContext(Dispatchers.IO) {
        cookieStore.ensureLoaded()
        try {
            portalClient.notices(columnId = columnId, page = page, pageSize = pageSize)
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
            }
            throw err
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    suspend fun loadNoticeColumns(): List<NoticeColumn> = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            val cols = portalClient.noticeColumns()
            updateSnapshot { it.copy(noticeColumns = cols, casNeedsRenew = false) }
            cols
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
            }
            throw err
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    fun cachedNoticeDetail(noticeId: String): NoticeDetail? = noticeDetailCache[noticeId]

    suspend fun loadNoticeDetail(
        noticeId: String,
        forceRefresh: Boolean = false,
    ): NoticeDetail = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            noticeDetailCache[noticeId]?.let { return@withContext it }
        }
        cookieStore.ensureLoaded()
        try {
            val detail = portalClient.noticeDetail(noticeId)
            noticeDetailCache[noticeId] = detail
            detail
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
            }
            throw err
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    fun resolvePortalUrl(raw: String?): String? = portalClient.resolveUrl(raw)

    fun noticeWebUrl(item: NoticeItem): String = portalClient.noticeWebUrl(item)

    // ---- 智慧图书馆（公开免登录）----

    suspend fun refreshLibraryOverview(): LibraryOverview = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        refreshLibraryOverviewInternal()
    }

    private suspend fun refreshLibraryOverviewInternal(): LibraryOverview {
        val baseOverview = libraryClient.overview()
        val overview = if (
            (baseOverview.occupancy == null || baseOverview.occupancyEstimatedFromSeats) &&
            librarySeatClient != null &&
            cookieStore.hasSsoToken()
        ) {
            val seatRatio = runCatching { librarySeatClient?.todaySeatSummary()?.toRatio() }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            if (seatRatio != null) {
                baseOverview.copy(
                    occupancy = seatRatio,
                    seats = seatRatio,
                    occupancyEstimatedFromSeats = true,
                )
            } else {
                baseOverview
            }
        } else {
            baseOverview
        }
        val now = System.currentTimeMillis()
        updateSnapshot { current ->
            current.copy(
                libraryOverview = overview,
                libraryUpdatedAt = now,
            )
        }
        return overview
    }

    suspend fun loadLibraryNews(page: Int = 1, pageSize: Int = 15): LibraryNewsPage =
        withContext(Dispatchers.IO) {
            libraryClient.news(page = page, pageSize = pageSize)
        }

    suspend fun loadLibraryDatabases(): List<LibraryDatabase> =
        withContext(Dispatchers.IO) {
            libraryClient.databases()
        }

    suspend fun loadLibraryDatabaseDetail(dbId: String): LibraryDatabaseDetail =
        withContext(Dispatchers.IO) {
            libraryClient.databaseDetail(dbId)
        }

    // ---- 消息中心（学校推送给本人的消息，只读）----

    suspend fun loadMessageApps(): List<MessageApp> = withContext(Dispatchers.IO) {
        val client = messageClient
            ?: throw UpstreamException.UpstreamFailure("消息中心未初始化")
        cookieStore.ensureLoaded()
        try {
            client.apps()
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
            }
            throw err
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    suspend fun loadMessagePage(
        page: Int = 1,
        pageSize: Int = 20,
        appId: String? = null,
        unreadOnly: Boolean = false,
    ): MessagePage = withContext(Dispatchers.IO) {
        val client = messageClient
            ?: throw UpstreamException.UpstreamFailure("消息中心未初始化")
        cookieStore.ensureLoaded()
        try {
            client.messages(
                page = page,
                pageSize = pageSize,
                appId = appId,
                unreadOnly = unreadOnly,
            )
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
            }
            throw err
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    suspend fun loadMessageDetail(
        id: String,
        msgId: String?,
        appId: String?,
    ): MessageDetail = withContext(Dispatchers.IO) {
        val client = messageClient
            ?: throw UpstreamException.UpstreamFailure("消息中心未初始化")
        cookieStore.ensureLoaded()
        try {
            client.detail(id = id, msgId = msgId, appId = appId)
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
            }
            throw err
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    // ---- 图书馆座位预约（本人记录，只读）----

    /**
     * 加载本人在座位预约系统里的记录（当前生效 / 最近 / 历史 / 违约）。
     * 未登录统一认证时返回 null，由调用方决定是否提示。
     */
    suspend fun loadLibrarySeatRecords(
        page: Int = 1,
        pageSize: Int = 10,
    ): LibrarySeatRecords? = withContext(Dispatchers.IO) {
        val seatClient = librarySeatClient ?: return@withContext null
        ensureLoaded()
        cookieStore.ensureLoaded()
        if (!cookieStore.hasSsoToken()) return@withContext null
        try {
            seatClient.records(page = page, pageSize = pageSize)
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
            }
            throw err
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    // ---- 空闲教室 ----

    suspend fun loadClassroomBuildings(forceRefresh: Boolean = false): List<ClassroomBuilding> =
        withContext(Dispatchers.IO) {
            ensureLoaded()
            val cached = _snapshot.value.classroomBuildings
            if (!forceRefresh && cached.isNotEmpty()) {
                return@withContext cached
            }
            cookieStore.ensureLoaded()
            try {
                val buildings = classroomClient.buildings()
                updateSnapshot { current ->
                    current.copy(
                        classroomBuildings = buildings,
                        casNeedsRenew = false,
                    )
                }
                buildings
            } catch (err: Throwable) {
                if (err is UpstreamException.SessionExpired) {
                    updateSnapshot { it.copy(casNeedsRenew = true) }
                }
                throw err
            } finally {
                runCatching { cookieStore.flush() }
            }
        }

    suspend fun loadClassroomCalendar(buildingId: String, date: String): ClassroomCalendar =
        withContext(Dispatchers.IO) {
            cookieStore.ensureLoaded()
            try {
                classroomClient.calendar(groupId = buildingId, date = date)
            } catch (err: Throwable) {
                if (err is UpstreamException.SessionExpired) {
                    updateSnapshot { it.copy(casNeedsRenew = true) }
                }
                throw err
            } finally {
                runCatching { cookieStore.flush() }
            }
        }

    // ---- 校园身份二维码（校园码）----

    suspend fun loadCampusQrCode(
        sceneId: String? = null,
        forcePageRefresh: Boolean = false,
    ): IdentityQrCode = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            val qrCode = identityQrCodeClient.loadQrCode(
                sceneQuery = sceneId,
                forcePageRefresh = forcePageRefresh,
            )
            updateSnapshot { current ->
                current.copy(
                    identityQrInfo = qrCode.info,
                    casNeedsRenew = false,
                )
            }
            qrCode
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
            }
            throw err
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    suspend fun clearAll() {
        noticeDetailCache.clear()
        inetCredentialStore.clear()
        inetAuthGeneration++
        stateMutex.withLock {
            _snapshot.value = CampusSnapshot()
            withContext(Dispatchers.IO) {
                persistence.save("")
            }
            loaded = true
        }
    }

    private suspend fun updateSnapshot(transform: (CampusSnapshot) -> CampusSnapshot) {
        stateMutex.withLock {
            val next = transform(_snapshot.value)
            _snapshot.value = next
            withContext(Dispatchers.IO) {
                persistence.save(json.encodeToString(next))
            }
        }
    }

    companion object {
        const val INET_HOST = "inet.cuc.edu.cn"
        const val DEFAULT_STALE_THRESHOLD_MILLIS = 15L * 60_000L
    }
}

/** DataStore 委托挂在文件作用域，避免多实例重复创建同文件 DataStore。 */
private val Context.campusDataStore: DataStore<Preferences> by preferencesDataStore(name = "cucbell_campus_cache")

class DataStoreCampusPersistence(context: Context) : CampusRepository.Persistence {
    private val appContext = context.applicationContext
    private val key = stringPreferencesKey("campus_snapshot_json")

    override suspend fun load(): String? = appContext.campusDataStore.data.first()[key]

    override suspend fun save(json: String) {
        appContext.campusDataStore.edit { prefs ->
            if (json.isEmpty()) {
                prefs.remove(key)
            } else {
                prefs[key] = json
            }
        }
    }
}
