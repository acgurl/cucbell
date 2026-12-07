package com.acgurl.cucbell.sync

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.LmsClient
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.LmsCourse
import com.acgurl.cucbell.parsing.LmsCourseDetail
import com.acgurl.cucbell.parsing.LmsSemester
import com.acgurl.cucbell.parsing.normalizeLmsCourses
import com.acgurl.cucbell.parsing.normalizeLmsSemester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
 * 畅课课程只读仓库（我的课程 / 学期 / 单课成绩构成、公告、章节）。
 *
 * 课程列表与学期持久化到 DataStore；单课详情按需拉取并只放内存缓存，
 * 避免每门课 6 个子接口的 N+1 请求在启动时全部打满。
 */
class LmsCourseRepository(
    private val persistence: Persistence,
    private val cookieStore: CookieStore,
    private val lmsClient: LmsClient,
) {

    interface Persistence {
        suspend fun load(): String?
        suspend fun save(json: String)
    }

    @Serializable
    data class LmsCourseSnapshot(
        val semesters: List<LmsSemester> = emptyList(),
        val courses: List<LmsCourse> = emptyList(),
        val updatedAt: Long? = null,
        val casNeedsRenew: Boolean = false,
        val lastError: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val loadMutex = Mutex()
    private val stateMutex = Mutex()
    private val detailCache = ConcurrentHashMap<Long, LmsCourseDetail>()

    @Volatile
    private var loaded = false

    /** 最近一次成功写入的完整 JSON，避免内容未变化的整快照写。 */
    @Volatile
    private var lastPersistedJson: String? = null

    private val _snapshot = MutableStateFlow(LmsCourseSnapshot())
    val snapshot: StateFlow<LmsCourseSnapshot> = _snapshot.asStateFlow()

    suspend fun ensureLoaded() {
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return@withLock
            withContext(Dispatchers.IO) {
                val raw = persistence.load()
                if (!raw.isNullOrBlank()) {
                    runCatching { json.decodeFromString<LmsCourseSnapshot>(raw) }
                        .onSuccess {
                            _snapshot.value = it
                            lastPersistedJson = raw
                        }
                }
                loaded = true
            }
        }
    }

    /** 拉取学期列表与全部课程；学期接口失败时保留旧学期，不阻塞课程列表。 */
    suspend fun refreshCourses(): List<LmsCourse> = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            val semesters = runCatching {
                lmsClient.semesters().semesters.orEmpty().map { normalizeLmsSemester(it) }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                if (err is UpstreamException.SessionExpired || err is UpstreamException.Transport) throw err
            }.getOrNull()
            val courses = normalizeLmsCourses(lmsClient.myCourses(pageSize = 100).courses)
            val now = System.currentTimeMillis()
            updateSnapshot { current ->
                current.copy(
                    semesters = semesters ?: current.semesters,
                    courses = courses,
                    updatedAt = now,
                    casNeedsRenew = false,
                    lastError = null,
                )
            }
            courses
        } catch (err: Throwable) {
            if (err is UpstreamException.SessionExpired) {
                updateSnapshot { it.copy(casNeedsRenew = true, lastError = err.message) }
            } else if (err !is CancellationException) {
                updateSnapshot { it.copy(lastError = err.message) }
            }
            throw err
        } finally {
            cookieStore.flushSafely()
        }
    }

    fun cachedDetail(courseId: Long): LmsCourseDetail? = detailCache[courseId]

    suspend fun loadCourseDetail(
        courseId: Long,
        forceRefresh: Boolean = false,
    ): LmsCourseDetail = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            detailCache[courseId]?.let { return@withContext it }
        }
        cookieStore.ensureLoaded()
        try {
            val detail = lmsClient.courseDetail(courseId)
            detailCache[courseId] = detail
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

    suspend fun clearAll() {
        detailCache.clear()
        stateMutex.withLock {
            _snapshot.value = LmsCourseSnapshot()
            withContext(Dispatchers.IO) {
                persistence.save("")
                lastPersistedJson = ""
            }
            loaded = true
        }
    }

    private suspend fun updateSnapshot(transform: (LmsCourseSnapshot) -> LmsCourseSnapshot) {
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
}

/** DataStore 委托挂在文件作用域，避免多实例重复创建同文件 DataStore。 */
private val Context.lmsCourseDataStore: DataStore<Preferences> by preferencesDataStore(name = "cucbell_lms_course_cache")

class DataStoreLmsCoursePersistence(context: Context) : LmsCourseRepository.Persistence {
    private val appContext = context.applicationContext
    private val key = stringPreferencesKey("lms_course_snapshot_json")

    override suspend fun load(): String? = appContext.lmsCourseDataStore.data.first()[key]

    override suspend fun save(json: String) {
        appContext.lmsCourseDataStore.edit { prefs ->
            if (json.isEmpty()) {
                prefs.remove(key)
            } else {
                prefs[key] = json
            }
        }
    }
}
