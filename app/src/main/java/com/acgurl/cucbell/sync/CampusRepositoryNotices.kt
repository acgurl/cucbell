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

suspend fun CampusRepository.refreshNoticesOverview(): NoticePage = withContext(Dispatchers.IO) {
    ensureLoaded()
    cookieStore.ensureLoaded()
    try {
        refreshNoticesOverviewInternal()
    } finally {
        cookieStore.flushSafely()
    }
}


internal suspend fun CampusRepository.refreshNoticesOverviewInternal(): NoticePage {
    return try {
        val columns = runCatching { portalClient.noticeColumns() }
            .onFailure {
                if (it is CancellationException) throw it
                if (it is UpstreamException.SessionExpired) throw it
            }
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


suspend fun CampusRepository.loadNoticePage(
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
        cookieStore.flushSafely()
    }
}


suspend fun CampusRepository.loadNoticeColumns(): List<NoticeColumn> = withContext(Dispatchers.IO) {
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
        cookieStore.flushSafely()
    }
}


fun CampusRepository.cachedNoticeDetail(noticeId: String): NoticeDetail? = noticeDetailCache[noticeId]


suspend fun CampusRepository.loadNoticeDetail(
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
        cookieStore.flushSafely()
    }
}


fun CampusRepository.resolvePortalUrl(raw: String?): String? = portalClient.resolveUrl(raw)


fun CampusRepository.noticeWebUrl(item: NoticeItem): String = portalClient.noticeWebUrl(item)

// ---- 智慧图书馆（公开免登录）----

