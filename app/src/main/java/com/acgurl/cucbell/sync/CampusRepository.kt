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
import com.acgurl.cucbell.net.LibrarySpaceClient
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
    internal val persistence: Persistence,
    internal val cookieStore: CookieStore,
    internal val inetCredentialStore: InetCredentialStore,
    internal val cardClient: CardClient,
    internal val inetClient: InetClient,
    internal val portalClient: PortalClient,
    internal val identityQrCodeClient: IdentityQrCodeClient,
    internal val libraryClient: LibraryClient,
    internal val classroomClient: ClassroomClient,
    internal val librarySeatClient: LibrarySeatClient? = null,
    internal val librarySpaceClient: LibrarySpaceClient? = null,
    internal val messageClient: MessageClient? = null,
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

    internal val json = Json { ignoreUnknownKeys = true; isLenient = true }
    internal val loadMutex = Mutex()
    internal val stateMutex = Mutex()
    internal val overviewMutex = Mutex()
    internal val inetReauthMutex = Mutex()

    @Volatile
    internal var inetAuthGeneration: Long = 0L

    @Volatile
    internal var loaded = false

    /** 最近一次成功写入的完整 JSON，用于跳过内容未变化的整快照写。 */
    @Volatile
    private var lastPersistedJson: String? = null

    internal val _snapshot = MutableStateFlow(CampusSnapshot())
    val snapshot: StateFlow<CampusSnapshot> = _snapshot.asStateFlow()

    val inetCredentialState: StateFlow<InetCredentialStore.SavedState>
        get() = inetCredentialStore.savedState

    internal val noticeDetailCache = ConcurrentHashMap<String, NoticeDetail>()

    suspend fun ensureLoaded() {
        inetCredentialStore.ensureLoaded()
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return@withLock
            withContext(Dispatchers.IO) {
                val raw = persistence.load()
                if (!raw.isNullOrBlank()) {
                    runCatching { json.decodeFromString<CampusSnapshot>(raw) }
                        .onSuccess {
                            _snapshot.value = it
                            lastPersistedJson = raw
                        }
                }
                loaded = true
            }
        }
    }

    suspend fun hasSavedInetCredentials(): Boolean {
        inetCredentialStore.ensureLoaded()
        return inetCredentialStore.hasSavedCredentials()
    }

    suspend fun clearAll() {
        noticeDetailCache.clear()
        inetCredentialStore.clear()
        inetAuthGeneration++
        stateMutex.withLock {
            _snapshot.value = CampusSnapshot()
            withContext(Dispatchers.IO) {
                persistence.save("")
                lastPersistedJson = ""
            }
            loaded = true
        }
    }

    internal suspend fun updateSnapshot(transform: (CampusSnapshot) -> CampusSnapshot) {
        stateMutex.withLock {
            val next = transform(_snapshot.value)
            _snapshot.value = next
            val encoded = json.encodeToString(next)
            if (encoded != lastPersistedJson) {
                withContext(Dispatchers.IO) {
                    persistence.save(encoded)
                    lastPersistedJson = encoded
                }
            }
        }
    }

    companion object {
        const val INET_HOST = "inet.cuc.edu.cn"
        const val DEFAULT_STALE_THRESHOLD_MILLIS = 15L * 60_000L
    }

}
