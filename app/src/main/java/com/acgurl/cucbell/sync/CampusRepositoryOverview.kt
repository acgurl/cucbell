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

suspend fun CampusRepository.refreshOverviewIfStale(
    thresholdMillis: Long = CampusRepository.DEFAULT_STALE_THRESHOLD_MILLIS,
): CampusRepository.OverviewRefreshReport? = withContext(Dispatchers.IO) {
    ensureLoaded()
    cookieStore.ensureLoaded()
    val snap = _snapshot.value
    val now = System.currentTimeMillis()
    val latest = maxOf(snap.cardUpdatedAt ?: 0L, snap.noticesUpdatedAt ?: 0L)
    val libraryFresh = snap.libraryUpdatedAt != null && now - snap.libraryUpdatedAt < thresholdMillis
    val needsBillFallback = snap.needsCardLedgerBackfill()
    // 校园网有独立时间戳：卡/公告都新鲜时不能连带把过期的流量数据判为新鲜
    val inetStale = snap.inetUpdatedAt?.let { now - it >= thresholdMillis }
        ?: (snap.inetLoggedIn || cookieStore.hasDomainCookies(CampusRepository.INET_HOST) ||
            inetCredentialStore.hasSavedCredentials())
    if (!needsBillFallback && libraryFresh && !inetStale &&
        latest > 0L && now - latest < thresholdMillis
    ) {
        return@withContext null
    }
    refreshOverview(force = false)
}


suspend fun CampusRepository.refreshOverview(force: Boolean = true): CampusRepository.OverviewRefreshReport =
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
                librarySpaceClient?.clearSessionCache()
            }

            val shouldRefreshInet = hasSso && (
                _snapshot.value.inetLoggedIn ||
                    cookieStore.hasDomainCookies(CampusRepository.INET_HOST) ||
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

            val report = CampusRepository.OverviewRefreshReport(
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
            cookieStore.flushSafely()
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


suspend fun CampusRepository.refreshCard(includeBills: Boolean = true): CardAccount =
    withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            refreshCardInternal(includeBills)
        } finally {
            cookieStore.flushSafely()
        }
    }


private suspend fun CampusRepository.refreshCardInternal(includeBills: Boolean): CardAccount {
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


suspend fun CampusRepository.loadCardTransactions(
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
        cookieStore.flushSafely()
    }
}

// ---- 校园网 ----

