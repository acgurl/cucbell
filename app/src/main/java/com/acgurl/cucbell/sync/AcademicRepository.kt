package com.acgurl.cucbell.sync

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.acgurl.cucbell.net.BkjwClient
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.AcademicNormalizer
import com.acgurl.cucbell.parsing.AcademicProgress
import com.acgurl.cucbell.parsing.ExamSnapshot
import com.acgurl.cucbell.parsing.GradeItem
import com.acgurl.cucbell.parsing.ProgramCourse
import com.acgurl.cucbell.parsing.StudentStatus
import com.acgurl.cucbell.parsing.Term
import com.acgurl.cucbell.parsing.normalizeTermRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * 教务扩展数据仓库（考试安排 / 成绩 GPA / 学业完成进度 / 培养方案课程）。
 * 采用 DataStore JSON 快照持久化，不改动 Room 表结构。
 */
class AcademicRepository(
    private val persistence: Persistence,
    private val cookieStore: CookieStore,
    private val bkjwClient: BkjwClient,
) {

    interface Persistence {
        suspend fun load(): String?
        suspend fun save(json: String)
    }

    @Serializable
    data class AcademicSnapshot(
        val terms: List<Term> = emptyList(),
        val selectedExamTermCode: String? = null,
        val examSnapshot: ExamSnapshot? = null,
        val grades: List<GradeItem> = emptyList(),
        val gradesUpdatedAt: Long? = null,
        val progress: AcademicProgress? = null,
        val progressUpdatedAt: Long? = null,
        val studentStatus: StudentStatus? = null,
        val studentStatusUpdatedAt: Long? = null,
        val casNeedsRenew: Boolean = false,
        val lastError: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val loadMutex = Mutex()
    private val stateMutex = Mutex()
    private val programCoursesCache = ConcurrentHashMap<String, List<ProgramCourse>>()

    @Volatile
    private var loaded = false

    /** 最近一次成功写入的完整 JSON，避免内容未变化的整快照写。 */
    @Volatile
    private var lastPersistedJson: String? = null

    private val _snapshot = MutableStateFlow(AcademicSnapshot())
    val snapshot: StateFlow<AcademicSnapshot> = _snapshot.asStateFlow()

    suspend fun ensureLoaded() {
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return@withLock
            withContext(Dispatchers.IO) {
                val raw = persistence.load()
                if (!raw.isNullOrBlank()) {
                    runCatching { json.decodeFromString<AcademicSnapshot>(raw) }
                        .onSuccess {
                            _snapshot.value = it
                            lastPersistedJson = raw
                        }
                }
                loaded = true
            }
        }
    }

    suspend fun refreshExamsIfStale(
        thresholdMillis: Long = DEFAULT_STALE_THRESHOLD_MILLIS,
    ): ExamSnapshot? = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        if (!cookieStore.hasSsoToken()) return@withContext null
        val snap = _snapshot.value.examSnapshot
        val now = System.currentTimeMillis()
        if (snap != null && snap.updatedAt > 0L && now - snap.updatedAt < thresholdMillis) {
            return@withContext snap
        }
        runCatching { refreshExams(termCode = null) }.getOrNull()
    }

    suspend fun refreshExams(termCode: String? = null): ExamSnapshot =
        withContext(Dispatchers.IO) {
            ensureLoaded()
            cookieStore.ensureLoaded()
            try {
                val termsDeferred = coroutineScope {
                    val currentJob = async { bkjwClient.currentTerm(forceRefresh = false) }
                    val allJob = async {
                        runCatching { bkjwClient.allTerms().map(::normalizeTermRow) }
                            .onFailure {
                                if (it is CancellationException) throw it
                                if (it is UpstreamException.SessionExpired) throw it
                            }
                            .getOrDefault(emptyList())
                    }
                    normalizeTermRow(currentJob.await()) to allJob.await()
                }
                val (currentTerm, allTerms) = termsDeferred
                val availableTerms = allTerms.ifEmpty { listOf(currentTerm) }
                val targetTerm = termCode?.takeIf { it.isNotBlank() }
                    ?: _snapshot.value.selectedExamTermCode?.takeIf { it.isNotBlank() }
                    ?: currentTerm.code
                    ?: throw UpstreamException.UpstreamFailure("无法确定当前学年学期")

                val (examRows, unscheduledRows, summaryRow) = coroutineScope {
                    val examsJob = async { bkjwClient.examRows(targetTerm) }
                    val unscheduledJob = async {
                        runCatching { bkjwClient.unscheduledExamRows(targetTerm) }
                            .onFailure {
                                if (it is CancellationException) throw it
                                if (it is UpstreamException.SessionExpired) throw it
                            }
                            .getOrDefault(emptyList())
                    }
                    val summaryJob = async {
                        runCatching { bkjwClient.examSummaryRow(targetTerm) }
                            .onFailure {
                                if (it is CancellationException) throw it
                                if (it is UpstreamException.SessionExpired) throw it
                            }
                            .getOrNull()
                    }
                    Triple(examsJob.await(), unscheduledJob.await(), summaryJob.await())
                }

                val now = System.currentTimeMillis()
                val examSnapshot = AcademicNormalizer.buildExamSnapshot(
                    termCode = targetTerm,
                    examRows = examRows,
                    unscheduledRows = unscheduledRows,
                    summaryRow = summaryRow,
                    updatedAt = now,
                )
                updateSnapshot { current ->
                    current.copy(
                        terms = availableTerms,
                        selectedExamTermCode = targetTerm,
                        examSnapshot = examSnapshot,
                        casNeedsRenew = false,
                        lastError = null,
                    )
                }
                examSnapshot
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

    suspend fun refreshGrades(): List<GradeItem> = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            val rows = bkjwClient.gradeRows()
            val normalized = rows.mapNotNull(AcademicNormalizer::normalizeGradeRow)
                .sortedWith(compareByDescending<GradeItem> { it.termCode }.thenBy { it.courseName })
            val now = System.currentTimeMillis()
            updateSnapshot { current ->
                current.copy(
                    grades = normalized,
                    gradesUpdatedAt = now,
                    casNeedsRenew = false,
                    lastError = null,
                )
            }
            normalized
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

    suspend fun refreshProgress(): AcademicProgress? = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            val program = bkjwClient.academicProgram() ?: return@withContext null
            val studentId = program.studentId?.trim()?.takeIf { it.isNotEmpty() }
                ?: bkjwClient.resolveStudentId()
                ?: throw UpstreamException.UpstreamFailure("无法获取学号以查询学业进度")
            val programCode = program.programCode?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw UpstreamException.UpstreamFailure("培养方案代码为空")
            val gradGradeCode = program.gradGradeCode?.trim().orEmpty()
            val termCode = runCatching { bkjwClient.currentTerm(forceRefresh = false).DM }
                .onFailure {
                    if (it is CancellationException) throw it
                    if (it is UpstreamException.SessionExpired) throw it
                }
                .getOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: _snapshot.value.selectedExamTermCode
                ?: ""

            val rawGroups = bkjwClient.academicGroups(
                studentId = studentId,
                programCode = programCode,
                gradGradeCode = gradGradeCode,
                termCode = termCode,
            )

            // 并发补充总在修学分与未通过课组在修学分（上游 cxscfakz.do 的 XKXF 恒为 0）
            val (totalSelected, groupSelectedMap) = coroutineScope {
                val totalJob = async {
                    runCatching {
                        bkjwClient.academicSelectedCredits(
                            studentId = studentId,
                            programCode = programCode,
                            gradGradeCode = gradGradeCode,
                            termCode = termCode,
                        )?.selectedCredits?.let { it.doubleOrNull ?: it.contentOrNull?.trim()?.toDoubleOrNull() }
                    }.onFailure {
                        if (it is CancellationException) throw it
                        if (it is UpstreamException.SessionExpired) throw it
                    }.getOrNull()
                }
                val unpassedJobs = rawGroups.mapNotNull { row ->
                    val gid = row.groupId?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val gtype = row.groupTypeCode?.trim()?.takeIf { it.isNotEmpty() }
                    val passed = row.passedFlag?.contentOrNull?.trim() in listOf("1", "true")
                    if (passed) return@mapNotNull null
                    async {
                        val sel = runCatching {
                            bkjwClient.academicSelectedCredits(
                                studentId = studentId,
                                programCode = programCode,
                                gradGradeCode = gradGradeCode,
                                termCode = termCode,
                                groupType = gtype,
                                groupId = gid,
                            )?.selectedCredits?.let { it.doubleOrNull ?: it.contentOrNull?.trim()?.toDoubleOrNull() }
                        }.onFailure {
                            if (it is CancellationException) throw it
                            if (it is UpstreamException.SessionExpired) throw it
                        }.getOrNull()
                        gid to sel
                    }
                }
                val map = unpassedJobs.awaitAll().mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
                totalJob.await() to map
            }

            val groups = rawGroups.mapNotNull { row ->
                val gid = row.groupId?.trim()
                AcademicNormalizer.normalizeAcademicGroup(
                    row = row,
                    fallbackSelectedCredits = gid?.let { groupSelectedMap[it] },
                )
            }

            val progress = AcademicNormalizer.normalizeAcademicProgram(
                program = program,
                termCode = termCode.takeIf { it.isNotEmpty() },
                groups = groups,
                totalSelectedCredits = totalSelected,
            )
            val now = System.currentTimeMillis()
            updateSnapshot { current ->
                current.copy(
                    progress = progress,
                    progressUpdatedAt = now,
                    casNeedsRenew = false,
                    lastError = null,
                )
            }
            progress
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

    /** 学籍基本信息（xjxxbg，白名单字段）。 */
    suspend fun refreshStudentStatus(): StudentStatus? = withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            val row = bkjwClient.studentStatus()
            val status = AcademicNormalizer.normalizeStudentStatus(row)
            val now = System.currentTimeMillis()
            updateSnapshot { current ->
                current.copy(
                    studentStatus = status,
                    studentStatusUpdatedAt = now,
                    casNeedsRenew = false,
                    lastError = null,
                )
            }
            status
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

    suspend fun loadProgramCourses(
        programCode: String,
        forceRefresh: Boolean = false,
    ): List<ProgramCourse> = withContext(Dispatchers.IO) {
        val cleanCode = programCode.trim()
        require(cleanCode.isNotEmpty()) { "培养方案代码为空" }
        if (!forceRefresh) {
            programCoursesCache[cleanCode]?.let { return@withContext it }
        }
        cookieStore.ensureLoaded()
        try {
            val rows = bkjwClient.programCourses(cleanCode)
            val courses = rows.mapNotNull(AcademicNormalizer::normalizeProgramCourse)
            programCoursesCache[cleanCode] = courses
            courses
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
        programCoursesCache.clear()
        stateMutex.withLock {
            _snapshot.value = AcademicSnapshot()
            withContext(Dispatchers.IO) {
                persistence.save("")
                lastPersistedJson = ""
            }
            loaded = true
        }
    }

    private suspend fun updateSnapshot(transform: (AcademicSnapshot) -> AcademicSnapshot) {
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
        const val DEFAULT_STALE_THRESHOLD_MILLIS = 15L * 60_000L
    }
}

/** DataStore 委托挂在文件作用域，避免多实例重复创建同文件 DataStore。 */
private val Context.academicDataStore: DataStore<Preferences> by preferencesDataStore(name = "cucbell_academic_cache")

class DataStoreAcademicPersistence(context: Context) : AcademicRepository.Persistence {
    private val appContext = context.applicationContext
    private val key = stringPreferencesKey("academic_snapshot_json")

    override suspend fun load(): String? = appContext.academicDataStore.data.first()[key]

    override suspend fun save(json: String) {
        appContext.academicDataStore.edit { prefs ->
            if (json.isEmpty()) {
                prefs.remove(key)
            } else {
                prefs[key] = json
            }
        }
    }
}
