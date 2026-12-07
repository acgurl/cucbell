package com.acgurl.cucbell.sync

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.acgurl.cucbell.net.ActivityClient
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.ActivityCategory
import com.acgurl.cucbell.parsing.ActivityDetail
import com.acgurl.cucbell.parsing.ActivityFavorite
import com.acgurl.cucbell.parsing.ActivityHome
import com.acgurl.cucbell.parsing.ActivityPage
import com.acgurl.cucbell.parsing.ActivityRegistration
import com.acgurl.cucbell.parsing.ActivityTicket
import com.acgurl.cucbell.util.catchingNonCancellation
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
 * 校园活动数据仓库：首页推荐 / 分类 / 我的报名、想看、票券使用 DataStore 快照缓存，
 * 列表与详情按需直连上游，不与校园卡、公告等模块共享刷新链路。
 */
class ActivityRepository(
    internal val persistence: Persistence,
    internal val cookieStore: CookieStore,
    internal val client: ActivityClient,
) {

    interface Persistence {
        suspend fun load(): String?
        suspend fun save(json: String)
    }

    @Serializable
    data class ActivitySnapshot(
        val home: ActivityHome? = null,
        val categories: List<ActivityCategory> = emptyList(),
        val registrations: List<ActivityRegistration> = emptyList(),
        val favorites: List<ActivityFavorite> = emptyList(),
        val tickets: List<ActivityTicket> = emptyList(),
        val homeUpdatedAt: Long? = null,
        val mineUpdatedAt: Long? = null,
        val casNeedsRenew: Boolean = false,
        val lastError: String? = null,
    )

    data class MineResult(
        val registrations: List<ActivityRegistration>,
        val favorites: List<ActivityFavorite>,
        val tickets: List<ActivityTicket>,
        val error: Throwable? = null,
    )

    internal val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val loadMutex = Mutex()
    private val stateMutex = Mutex()
    private val homeMutex = Mutex()
    private val mineMutex = Mutex()

    @Volatile
    private var loaded = false

    @Volatile
    private var lastPersistedJson: String? = null

    private val _snapshot = MutableStateFlow(ActivitySnapshot())
    val snapshot: StateFlow<ActivitySnapshot> = _snapshot.asStateFlow()

    private val detailCache = ConcurrentHashMap<Long, ActivityDetail>()

    suspend fun ensureLoaded() {
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return@withLock
            withContext(Dispatchers.IO) {
                val raw = persistence.load()
                if (!raw.isNullOrBlank()) {
                    runCatching { json.decodeFromString<ActivitySnapshot>(raw) }
                        .onSuccess {
                            _snapshot.value = it
                            lastPersistedJson = raw
                        }
                }
                loaded = true
            }
        }
    }

    suspend fun clearAll() {
        detailCache.clear()
        stateMutex.withLock {
            _snapshot.value = ActivitySnapshot()
            withContext(Dispatchers.IO) {
                persistence.save("")
                lastPersistedJson = ""
            }
            loaded = true
        }
    }

    internal suspend fun updateSnapshot(transform: (ActivitySnapshot) -> ActivitySnapshot) {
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

    suspend fun refreshHomeIfStale(
        thresholdMillis: Long = DEFAULT_STALE_THRESHOLD_MILLIS,
    ): ActivityHome? = withContext(Dispatchers.IO) {
        ensureLoaded()
        val updatedAt = _snapshot.value.homeUpdatedAt ?: 0L
        if (updatedAt > 0L && System.currentTimeMillis() - updatedAt < thresholdMillis) {
            return@withContext null
        }
        refreshHome(force = false)
    }

    suspend fun refreshHome(force: Boolean = true): ActivityHome = withContext(Dispatchers.IO) {
        homeMutex.withLock {
            ensureLoaded()
            cookieStore.ensureLoaded()
            if (force) client.clearSessionCache()
            try {
                val home = client.home()
                val now = System.currentTimeMillis()
                updateSnapshot { current ->
                    current.copy(
                        home = home,
                        categories = home.categories,
                        homeUpdatedAt = now,
                        casNeedsRenew = false,
                        lastError = null,
                    )
                }
                home
            } catch (err: Throwable) {
                if (err is UpstreamException.SessionExpired) {
                    updateSnapshot { it.copy(casNeedsRenew = true) }
                }
                throw err
            } finally {
                cookieStore.flushSafely()
            }
        }
    }

    /** 我的报名 / 想看 / 票券并发刷新；单个接口失败时保留旧缓存，不撕裂其余数据。 */
    suspend fun refreshMine(): MineResult = withContext(Dispatchers.IO) {
        mineMutex.withLock {
            ensureLoaded()
            cookieStore.ensureLoaded()
            val result = coroutineScope {
                val registrations = async { catchingNonCancellation { client.myRegistrations() } }
                val favorites = async { catchingNonCancellation { client.favorites() } }
                val tickets = async { catchingNonCancellation { client.tickets() } }
                Triple(registrations.await(), favorites.await(), tickets.await())
            }
            val (regResult, favResult, ticketResult) = result
            val errors = listOfNotNull(
                regResult.exceptionOrNull(),
                favResult.exceptionOrNull(),
                ticketResult.exceptionOrNull(),
            )
            val sessionExpired = errors.firstOrNull { it is UpstreamException.SessionExpired }
            val now = System.currentTimeMillis()

            updateSnapshot { current ->
                current.copy(
                    registrations = regResult.getOrNull() ?: current.registrations,
                    favorites = favResult.getOrNull() ?: current.favorites,
                    tickets = ticketResult.getOrNull() ?: current.tickets,
                    mineUpdatedAt = if (errors.isEmpty()) now else current.mineUpdatedAt,
                    casNeedsRenew = if (sessionExpired != null) true else current.casNeedsRenew,
                    lastError = errors.firstOrNull()?.message,
                )
            }
            cookieStore.flushSafely()

            sessionExpired?.let { throw it }
            val snap = _snapshot.value
            MineResult(
                registrations = snap.registrations,
                favorites = snap.favorites,
                tickets = snap.tickets,
                error = errors.firstOrNull(),
            )
        }
    }

    suspend fun loadActivities(
        page: Int,
        pageSize: Int,
        search: String? = null,
        categoryId: Long? = null,
        time: String? = null,
    ): ActivityPage = withContext(Dispatchers.IO) {
        cookieStore.ensureLoaded()
        try {
            client.activities(page, pageSize, search, categoryId, time)
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true) }
            }
            throw err
        } finally {
            cookieStore.flushSafely()
        }
    }

    fun cachedDetail(id: Long): ActivityDetail? = detailCache[id]

    suspend fun loadDetail(id: Long, forceRefresh: Boolean = false): ActivityDetail =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                detailCache[id]?.let { return@withContext it }
            }
            cookieStore.ensureLoaded()
            try {
                val detail = client.detail(id)
                detailCache[id] = detail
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

    fun activityWebUrl(id: Long?): String? = client.activityWebUrl(id)

    companion object {
        const val DEFAULT_STALE_THRESHOLD_MILLIS = 15L * 60_000L
    }
}

/** DataStore 委托挂在文件作用域，避免多实例重复创建同文件 DataStore。 */
private val Context.activityDataStore: DataStore<Preferences> by preferencesDataStore(name = "cucbell_activity_cache")

class DataStoreActivityPersistence(context: Context) : ActivityRepository.Persistence {
    private val appContext = context.applicationContext
    private val key = stringPreferencesKey("activity_snapshot_json")

    override suspend fun load(): String? = appContext.activityDataStore.data.first()[key]

    override suspend fun save(json: String) {
        appContext.activityDataStore.edit { prefs ->
            if (json.isEmpty()) {
                prefs.remove(key)
            } else {
                prefs[key] = json
            }
        }
    }
}