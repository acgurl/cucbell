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

suspend fun CampusRepository.loadMessageApps(): List<MessageApp> = withContext(Dispatchers.IO) {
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


suspend fun CampusRepository.loadMessagePage(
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


suspend fun CampusRepository.loadMessageDetail(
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


suspend fun CampusRepository.loadClassroomBuildings(forceRefresh: Boolean = false): List<ClassroomBuilding> =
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


suspend fun CampusRepository.loadClassroomCalendar(buildingId: String, date: String): ClassroomCalendar =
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


suspend fun CampusRepository.loadCampusQrCode(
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

