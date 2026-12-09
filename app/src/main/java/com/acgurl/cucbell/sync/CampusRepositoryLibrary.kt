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
import com.acgurl.cucbell.parsing.LibrarySpaceAvailability
import com.acgurl.cucbell.parsing.LibrarySpaceRecords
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

suspend fun CampusRepository.refreshLibraryOverview(): LibraryOverview = withContext(Dispatchers.IO) {
    ensureLoaded()
    cookieStore.ensureLoaded()
    refreshLibraryOverviewInternal()
}


internal suspend fun CampusRepository.refreshLibraryOverviewInternal(): LibraryOverview {
    val baseOverview = libraryClient.overview()
    val overview = if (
        (baseOverview.occupancy == null || baseOverview.occupancyEstimatedFromSeats) &&
        librarySeatClient != null &&
        cookieStore.hasSsoToken()
    ) {
        val seatSnapshot = runCatching { librarySeatClient?.todaySeatSnapshot() }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        val seatRatio = seatSnapshot?.summary?.toRatio()
        if (seatRatio != null) {
            baseOverview.copy(
                occupancy = seatRatio,
                seats = seatRatio,
                occupancyEstimatedFromSeats = true,
                seatAreas = seatSnapshot.areas,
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


suspend fun CampusRepository.loadLibraryNews(page: Int = 1, pageSize: Int = 15): LibraryNewsPage =
    withContext(Dispatchers.IO) {
        libraryClient.news(page = page, pageSize = pageSize)
    }


suspend fun CampusRepository.loadLibraryDatabases(): List<LibraryDatabase> =
    withContext(Dispatchers.IO) {
        libraryClient.databases()
    }


suspend fun CampusRepository.loadLibraryDatabaseDetail(dbId: String): LibraryDatabaseDetail =
    withContext(Dispatchers.IO) {
        libraryClient.databaseDetail(dbId)
    }

// ---- 消息中心（学校推送给本人的消息，只读）----


/**
 * 加载本人在座位预约系统里的记录（当前生效 / 最近 / 历史 / 违约）。
 * 未登录统一认证时返回 null，由调用方决定是否提示。
 */
suspend fun CampusRepository.loadLibrarySeatRecords(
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
        cookieStore.flushSafely()
    }
}

/**
 * 加载本人在空间预约系统里的记录（预约 / 违约 / 黑名单）。
 * 未登录统一认证时返回 null，由调用方决定是否提示。
 */
suspend fun CampusRepository.loadLibrarySpaceRecords(
    page: Int = 1,
    pageSize: Int = 10,
): LibrarySpaceRecords? = withContext(Dispatchers.IO) {
    val spaceClient = librarySpaceClient ?: return@withContext null
    ensureLoaded()
    cookieStore.ensureLoaded()
    if (!cookieStore.hasSsoToken()) return@withContext null
    try {
        spaceClient.records(page = page, pageSize = pageSize)
    } catch (err: Throwable) {
        if (err is UpstreamException.SessionExpired) {
            updateSnapshot { it.copy(casNeedsRenew = true) }
        }
        throw err
    } finally {
        cookieStore.flushSafely()
    }
}

/**
 * 加载图书馆（默认）某日的可预约空间；未登录统一认证时返回 null。
 */
suspend fun CampusRepository.loadLibrarySpaceAvailability(
    date: String? = null,
): LibrarySpaceAvailability? = withContext(Dispatchers.IO) {
    val spaceClient = librarySpaceClient ?: return@withContext null
    ensureLoaded()
    cookieStore.ensureLoaded()
    if (!cookieStore.hasSsoToken()) return@withContext null
    try {
        spaceClient.availability(date = date)
    } catch (err: Throwable) {
        if (err is UpstreamException.SessionExpired) {
            updateSnapshot { it.copy(casNeedsRenew = true) }
        }
        throw err
    } finally {
        cookieStore.flushSafely()
    }
}

// ---- 空闲教室 ----

