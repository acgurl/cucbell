package com.acgurl.cucbell.sync

import android.content.Context
import com.acgurl.cucbell.data.db.AppDatabase
import com.acgurl.cucbell.data.db.SemesterEntity
import com.acgurl.cucbell.data.db.SyncStateEntity
import com.acgurl.cucbell.net.BkjwClient
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.LmsClient
import com.acgurl.cucbell.net.RawAdjustRow
import com.acgurl.cucbell.net.RawPeriodRow
import com.acgurl.cucbell.net.RawProfileRow
import com.acgurl.cucbell.net.RawScheduleRow
import com.acgurl.cucbell.net.RawTermConfigRow
import com.acgurl.cucbell.net.RawUnscheduledCourseRow
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.AcademicNormalizer
import com.acgurl.cucbell.parsing.compareSlots
import com.acgurl.cucbell.parsing.dedupeSlots
import com.acgurl.cucbell.parsing.groupCourses
import com.acgurl.cucbell.parsing.normalizeAdjustment
import com.acgurl.cucbell.parsing.normalizePeriodRow
import com.acgurl.cucbell.parsing.normalizeProfileRow
import com.acgurl.cucbell.parsing.normalizeScheduleRow
import com.acgurl.cucbell.parsing.normalizeTermConfig
import com.acgurl.cucbell.parsing.normalizeTermRow
import com.acgurl.cucbell.parsing.normalizeTodos
import com.acgurl.cucbell.reminder.AlarmLedgerManager
import com.acgurl.cucbell.reminder.CampusReminderPlanner
import com.acgurl.cucbell.reminder.CourseReminderScheduler
import com.acgurl.cucbell.reminder.TodoReminderScheduler
import com.acgurl.cucbell.util.AppLog
import com.acgurl.cucbell.util.catchingNonCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 同步编排（设计 §5.1 / §5.2 / §5.3 / §10）：
 * - 教务与畅课两条链路完全独立，互不阻塞；
 * - 单源失败保留既有 Room 缓存不撕裂；
 * - SessionExpired 明确向上反馈并写入 sync_state，引导前台 WebView 续期（D12）；
 * - 落库后联动闹钟差量对账与待办 WorkManager 重排。
 */
class SyncCoordinator(
    private val cookieStore: CookieStore,
    private val bkjwClient: BkjwClient,
    private val lmsClient: LmsClient,
    private val database: AppDatabase,
    private val alarmLedgerManager: AlarmLedgerManager,
    private val todoReminderScheduler: TodoReminderScheduler,
    private val courseReminderScheduler: CourseReminderScheduler,
) {

    data class SyncReport(
        val timetableOk: Boolean,
        val todosOk: Boolean,
        val bkjwError: Throwable? = null,
        val lmsError: Throwable? = null,
        val termSwitched: Boolean = false,
        val timetableChanged: Boolean = false,
        val pendingAlarms: Int = 0,
        val newlyPendingAlarms: Int = 0,
        val syncedAtMillis: Long = System.currentTimeMillis(),
    ) {
        val needsRenew: Boolean
            get() = bkjwError is UpstreamException.SessionExpired ||
                lmsError is UpstreamException.SessionExpired

        val hasNetworkError: Boolean
            get() = bkjwError is UpstreamException.Transport ||
                lmsError is UpstreamException.Transport

        val errorSummary: String?
            get() {
                val parts = mutableListOf<String>()
                bkjwError?.let { parts.add("教务：${it.message ?: "同步失败"}") }
                lmsError?.let { parts.add("畅课：${it.message ?: "同步失败"}") }
                return parts.takeIf { it.isNotEmpty() }?.joinToString("；")
            }
    }

    private val syncMutex = Mutex()

    suspend fun fullSync(activityContext: Context? = null): SyncReport = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            cookieStore.ensureLoaded()
            val now = System.currentTimeMillis()
            val syncStateDao = database.syncStateDao()

            var timetableOk = false
            var todosOk = false
            var bkjwError: Throwable? = null
            var lmsError: Throwable? = null
            var termSwitched = false
            var timetableChanged = false

            try {
                // ---- 1. 教务同步（独立 try/catch，绝不阻塞畅课） ----
                try {
                    bkjwClient.clearTermCache()
                    val previousTermCode = syncStateDao.get(SyncStateEntity.KEY_LAST_TERM_CODE)?.value

                    // 学期与壳页学号互不依赖，先并行；拿到 termCode 后其余只读接口一次性并发，
                    // 把原来的 9 个串行请求压到约 3 个 RTT（设计 §5.1）。
                    val (termRow, studentId) = coroutineScope {
                        val termTask = async { bkjwClient.currentTerm(forceRefresh = true) }
                        val studentIdTask = async { bkjwClient.resolveStudentId() }
                        termTask.await() to studentIdTask.await()
                    }
                    val term = normalizeTermRow(termRow)
                    val termCode = term.code?.takeIf { it.isNotBlank() }
                        ?: throw UpstreamException.UpstreamFailure("学期代码为空")

                    termSwitched = previousTermCode != null && previousTermCode != termCode

                    val batch = coroutineScope {
                        val scheduleTask = async { bkjwClient.scheduleRows(termCode) }
                        val periodTask = async { bkjwClient.periodRows() }
                        val calendarTask = async {
                            catchingNonCancellation { bkjwClient.termConfig(termCode) }.getOrNull()
                        }
                        val periodConfigTask = async {
                            catchingNonCancellation { bkjwClient.periodConfig(termCode) }.getOrNull()
                        }
                        val profileTask = async {
                            studentId?.let {
                                catchingNonCancellation { bkjwClient.profile(it) }.getOrNull()
                            }
                        }
                        val adjustTask = async {
                            catchingNonCancellation { bkjwClient.adjustmentRows(termCode) }
                                .getOrDefault(emptyList())
                        }
                        val unscheduledTask = async {
                            catchingNonCancellation { bkjwClient.unscheduledCourseRows(termCode) }
                                .getOrDefault(emptyList())
                        }
                        BkjwBatch(
                            scheduleRows = scheduleTask.await(),
                            periodRows = periodTask.await(),
                            calendarConfig = calendarTask.await(),
                            periodConfig = periodConfigTask.await(),
                            profileRow = profileTask.await(),
                            adjustRows = adjustTask.await(),
                            unscheduledRows = unscheduledTask.await(),
                        )
                    }
                    val mergedConfig = mergeTermConfig(batch.calendarConfig, batch.periodConfig)
                    val scheduleRows = batch.scheduleRows
                    val periodRows = batch.periodRows
                    val profileRow = batch.profileRow
                    val adjustRows = batch.adjustRows
                    val unscheduledRows = batch.unscheduledRows
                    val unscheduledCourses = unscheduledRows.mapNotNull(AcademicNormalizer::normalizeUnscheduledCourse)

                    val slots = dedupeSlots(scheduleRows.map(::normalizeScheduleRow))
                        .sortedWith(::compareSlots)
                    val periods = periodRows.map(::normalizePeriodRow)
                        .sortedBy { it.index ?: Int.MAX_VALUE }
                    val termConfig = normalizeTermConfig(mergedConfig)
                    val studentProfile = normalizeProfileRow(profileRow)
                    val courses = groupCourses(slots)
                    val adjustments = adjustRows.map(::normalizeAdjustment)

                    val semesterEntity = SemesterEntity(
                        xnxqdm = termCode,
                        name = term.name,
                        termStart = termConfig.termStart,
                        totalWeeks = termConfig.totalWeeks ?: 19,
                        teachingWeeks = termConfig.teachingWeeks ?: 17,
                        isCurrent = true,
                    )
                    val periodEntities = TimetableIngestor.toPeriodEntities(termCode, periods)
                    val courseEntities = TimetableIngestor.toCourseEntities(termCode, courses)
                    val eventEntities = TimetableIngestor.expandEvents(
                        termCode = termCode,
                        termStart = termConfig.termStart,
                        slots = slots,
                        periods = periods,
                    )
                    val adjustmentEntities = TimetableIngestor.toAdjustmentEntities(termCode, adjustments)
                    val profileEntity = TimetableIngestor.toProfileEntity(studentProfile)

                    val timetableFingerprint = CampusReminderPlanner.timetableFingerprint(eventEntities)
                    val previousFingerprint = syncStateDao
                        .get(SyncStateEntity.KEY_TIMETABLE_FINGERPRINT)?.value
                        ?.takeIf { it.isNotBlank() }
                    timetableChanged = previousFingerprint != null &&
                        previousFingerprint != timetableFingerprint

                    database.replaceTimetableData(
                        termCode = termCode,
                        semester = semesterEntity,
                        profile = profileEntity,
                        periods = periodEntities,
                        courses = courseEntities,
                        events = eventEntities,
                        adjustments = adjustmentEntities,
                    )
                    syncStateDao.upsert(
                        SyncStateEntity(SyncStateEntity.KEY_BKJW_LAST_SYNC, now.toString(), now),
                    )
                    syncStateDao.upsert(
                        SyncStateEntity(SyncStateEntity.KEY_LAST_TERM_CODE, termCode, now),
                    )
                    syncStateDao.upsert(
                        SyncStateEntity(
                            SyncStateEntity.KEY_TIMETABLE_FINGERPRINT,
                            timetableFingerprint,
                            now,
                        ),
                    )
                    syncStateDao.upsert(
                        SyncStateEntity(
                            SyncStateEntity.KEY_UNSCHEDULED_COURSES_JSON,
                            Json.encodeToString(unscheduledCourses),
                            now,
                        ),
                    )
                    timetableOk = true
                    AppLog.i(
                        "Sync",
                        "教务同步成功 term=$termCode events=${eventEntities.size} courses=${courseEntities.size}",
                    )
                } catch (e: Throwable) {
                    // 协程取消不是同步失败：继续执行会把已取消的任务当成业务错误并写入误导性状态
                    if (e is CancellationException) throw e
                    bkjwError = e
                    AppLog.w("Sync", "教务同步失败：${e.message}", e)
                }

                // ---- 2. 畅课待办同步（独立 try/catch，保留本地重要标记） ----
                try {
                    val response = lmsClient.todos()
                    val normalized = normalizeTodos(response.todoList)
                    val todoDao = database.todoDao()
                    val existingTodos = todoDao.getAll()
                    val importantIds = existingTodos.filter { it.isImportant }.map { it.id }.toSet()
                    val todoEntities = TodoIngestor.ingest(
                        items = normalized,
                        importantIds = importantIds,
                        nowEpoch = now,
                    )
                    // 内容没变就不做全表删/插：避免无谓的 Room 失效、UI 重算与提醒对账
                    if (!TodoIngestor.sameContent(existingTodos, todoEntities)) {
                        todoDao.replaceAllPreservingImportance(todoEntities)
                    }
                    syncStateDao.upsert(
                        SyncStateEntity(SyncStateEntity.KEY_LMS_LAST_SYNC, now.toString(), now),
                    )
                    todosOk = true
                    AppLog.i("Sync", "畅课同步成功 todos=${todoEntities.size}")
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    lmsError = e
                    AppLog.w("Sync", "畅课同步失败：${e.message}", e)
                }

                // ---- 3. 同步状态与提醒联动 ----
                val needsRenew = bkjwError is UpstreamException.SessionExpired ||
                    lmsError is UpstreamException.SessionExpired
                syncStateDao.upsert(
                    SyncStateEntity(SyncStateEntity.KEY_NEEDS_RENEW, needsRenew.toString(), now),
                )

                if (termSwitched) {
                    // 学期切换后清空旧窗口闹钟，重建新学期窗口（设计 §5.3 / §10）
                    alarmLedgerManager.dismissAllCuc(activityContext)
                }

                val summary = alarmLedgerManager.reconcile(writeToSystem = false)
                todoReminderScheduler.rescheduleAll(now)
                courseReminderScheduler.reconcile()

                val report = SyncReport(
                    timetableOk = timetableOk,
                    todosOk = todosOk,
                    bkjwError = bkjwError,
                    lmsError = lmsError,
                    termSwitched = termSwitched,
                    timetableChanged = timetableChanged,
                    pendingAlarms = summary.pendingCount,
                    newlyPendingAlarms = summary.newlyPendingCount,
                    syncedAtMillis = now,
                )
                val errSummary = report.errorSummary
                if (errSummary != null) {
                    syncStateDao.upsert(SyncStateEntity(SyncStateEntity.KEY_LAST_ERROR, errSummary, now))
                } else {
                    syncStateDao.delete(SyncStateEntity.KEY_LAST_ERROR)
                }
                return@withLock report
            } finally {
                // 即使本次同步被取消，也要把已吸收的 Cookie 落盘
                cookieStore.flushSafely()
            }
        }
    }

    /** 前台生命周期节流同步（距上次任意源成功超过 30min 才触发，设计 §5.3）。 */
    suspend fun syncIfStale(
        activityContext: Context?,
        staleThresholdMillis: Long = STALE_THRESHOLD_MILLIS,
    ): SyncReport? {
        val syncStateDao = database.syncStateDao()
        val lastBkjw = syncStateDao.get(SyncStateEntity.KEY_BKJW_LAST_SYNC)?.value?.toLongOrNull() ?: 0L
        val lastLms = syncStateDao.get(SyncStateEntity.KEY_LMS_LAST_SYNC)?.value?.toLongOrNull() ?: 0L
        val latest = maxOf(lastBkjw, lastLms)
        val now = System.currentTimeMillis()
        if (latest > 0L && now - latest < staleThresholdMillis) {
            return null
        }
        return fullSync(activityContext)
    }

    private data class BkjwBatch(
        val scheduleRows: List<RawScheduleRow>,
        val periodRows: List<RawPeriodRow>,
        val calendarConfig: RawTermConfigRow?,
        val periodConfig: RawTermConfigRow?,
        val profileRow: RawProfileRow?,
        val adjustRows: List<RawAdjustRow>,
        val unscheduledRows: List<RawUnscheduledCourseRow>,
    )

    private fun mergeTermConfig(
        calendar: RawTermConfigRow?,
        periodConfig: RawTermConfigRow?,
    ): RawTermConfigRow? {
        if (calendar == null && periodConfig == null) return null
        return RawTermConfigRow(
            totalWeeks = calendar?.totalWeeks ?: periodConfig?.totalWeeks,
            teachingWeeks = calendar?.teachingWeeks ?: periodConfig?.teachingWeeks,
            termStart = calendar?.termStart?.takeIf { it.isNotBlank() } ?: periodConfig?.termStart,
            morningPeriods = periodConfig?.morningPeriods ?: calendar?.morningPeriods,
            afternoonPeriods = periodConfig?.afternoonPeriods ?: calendar?.afternoonPeriods,
            eveningPeriods = periodConfig?.eveningPeriods ?: calendar?.eveningPeriods,
        )
    }

    companion object {
        const val STALE_THRESHOLD_MILLIS = 30L * 60_000L
    }
}
