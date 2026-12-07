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
