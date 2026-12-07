package com.acgurl.cucbell.reminder

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.acgurl.cucbell.data.db.AlarmLedgerDao
import com.acgurl.cucbell.data.db.AlarmLedgerEntity
import com.acgurl.cucbell.data.db.ClassEventDao
import com.acgurl.cucbell.data.db.SemesterDao
import com.acgurl.cucbell.data.db.TodoDao
import com.acgurl.cucbell.data.settings.AlarmMode
import com.acgurl.cucbell.data.settings.AppSettings
import com.acgurl.cucbell.data.settings.SettingsRepository
import com.acgurl.cucbell.parsing.ExamItem
import com.acgurl.cucbell.util.AppLog
import com.acgurl.cucbell.util.Dates
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/**
 * 闹钟台账与差量编排器（设计 §6.4 / §6.5）：
 * - 默认仅规划：数据同步与策略变更仅更新台账中的待创建计划（PENDING），不主动写入系统时钟；
 * - 主动创建：仅当用户在首页或台账页主动点击创建按钮时，才通过 [createSingle] / [flushPendingAlarms] / [rewriteWindow] 写入系统时钟；
 * - 差量对账：确保系统时钟无重复闹钟且变更能及时清理。
 */
class AlarmLedgerManager(
    private val alarmLedgerDao: AlarmLedgerDao,
    private val classEventDao: ClassEventDao,
    private val semesterDao: SemesterDao,
    private val todoDao: TodoDao,
    private val settingsProvider: suspend () -> AppSettings,
    private val alarmWriter: AlarmWriter,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {

    constructor(
        alarmLedgerDao: AlarmLedgerDao,
        classEventDao: ClassEventDao,
        semesterDao: SemesterDao,
        todoDao: TodoDao,
        settingsRepository: SettingsRepository,
        alarmWriter: AlarmWriter,
    ) : this(
        alarmLedgerDao = alarmLedgerDao,
        classEventDao = classEventDao,
        semesterDao = semesterDao,
        todoDao = todoDao,
        settingsProvider = { settingsRepository.current() },
        alarmWriter = alarmWriter,
    )

    data class ReconcileSummary(
        val desiredCount: Int,
        val writtenNow: Int,
        val pendingCount: Int,
        val dismissedCount: Int,
        val newlyPendingCount: Int = 0,
    )

    enum class DismissOutcome {
        SKIPPED_PENDING,
        DISMISSED_SYSTEM,
        DISMISSED_LEDGER_ONLY,
        NOT_FOUND,
    }

    private val mutex = Mutex()

    suspend fun reconcile(
        activityContext: Context? = null,
        writeToSystem: Boolean = false,
    ): ReconcileSummary = withContext(ioDispatcher) {
        mutex.withLock {
            val settings = settingsProvider()
            val now = LocalDateTime.now()
            val nowEpoch = System.currentTimeMillis()
            val today = now.toLocalDate()
            val toDate = today.plusDays(settings.alarmWindowDays.toLong())

            val windowEvents = classEventDao.getInDateRange(Dates.format(today), Dates.format(toDate))
            val termEvents = if (settings.alarmMode == AlarmMode.WEEKLY) {
                semesterDao.getCurrent()?.let { classEventDao.getAllForTerm(it.xnxqdm) }.orEmpty()
            } else {
                emptyList()
            }
            val todos = todoDao.getAll()

            val desired = EarlyEightPlanner.plan(
                events = windowEvents,
                termEvents = termEvents,
                todos = todos,
                settings = settings,
                now = now,
            )
            val existing = alarmLedgerDao.getAll()
            val diff = EarlyEightPlanner.computeDiff(
                desired = desired,
                existingLedger = existing,
                nowEpoch = nowEpoch,
                mode = settings.alarmMode,
            )

            if (diff.toExpireKeys.isNotEmpty()) {
                alarmLedgerDao.markExpired(diff.toExpireKeys)
            }
            if (diff.toRemovePendingKeys.isNotEmpty()) {
                alarmLedgerDao.deleteByKeys(diff.toRemovePendingKeys)
            }

            val canWriteNow = writeToSystem && canLaunchAlarmIntentNow(activityContext)
            // 对账结果先收集、最后一次批量落库，避免每条闹钟一个事务
            val ledgerUpdates = mutableListOf<AlarmLedgerEntity>()
            var dismissedCount = 0
            for (entry in diff.toDismiss) {
                val ok = if (canWriteNow) {
                    withContext(mainDispatcher) {
                        alarmWriter.dismissAlarm(entry.label, activityContext)
                    }
                } else {
                    false
                }
                ledgerUpdates.add(entry.copy(status = AlarmLedgerEntity.STATUS_DISMISSED))
                if (ok) {
                    dismissedCount++
                }
            }

            val existingByKey = existing.associateBy { it.dedupKey }
            var writtenNow = 0
            var newlyPendingCount = 0
            for (plan in diff.toWrite) {
                val targetEpoch = plan.triggerEpochMillis()
                val alreadyPendingSame = existingByKey[plan.dedupKey]?.let { prev ->
                    prev.status == AlarmLedgerEntity.STATUS_PENDING &&
                        prev.hour == plan.hour &&
                        prev.minute == plan.minute &&
                        prev.label == plan.label &&
                        prev.weekday == plan.weekday &&
                        (plan.type == AlarmPlanType.WEEKLY_EARLY_EIGHT || prev.triggerAtEpoch == targetEpoch)
                } == true

                val ok = if (canWriteNow) {
                    withContext(mainDispatcher) {
                        alarmWriter.writeAlarm(plan, activityContext)
                    }
                } else {
                    false
                }
                ledgerUpdates.add(
                    AlarmLedgerEntity(
                        dedupKey = plan.dedupKey,
                        type = plan.type.wireValue,
                        label = plan.label,
                        triggerAtEpoch = targetEpoch,
                        hour = plan.hour,
                        minute = plan.minute,
                        weekday = plan.weekday,
                        writtenAt = if (ok) nowEpoch else null,
                        status = if (ok) {
                            AlarmLedgerEntity.STATUS_WRITTEN
                        } else {
                            AlarmLedgerEntity.STATUS_PENDING
                        },
                    ),
                )
                if (ok) {
                    writtenNow++
                } else if (!alreadyPendingSame) {
                    newlyPendingCount++
                }
            }
            if (ledgerUpdates.isNotEmpty()) {
                alarmLedgerDao.upsertAll(ledgerUpdates)
            }

            val totalPending = alarmLedgerDao.getByStatus(AlarmLedgerEntity.STATUS_PENDING).size
            AppLog.i(
                "AlarmLedger",
                "对账完成 desired=${desired.size}, writeToSystem=$writeToSystem, writtenNow=$writtenNow, pending=$totalPending, newlyPending=$newlyPendingCount, dismissed=$dismissedCount",
            )
            ReconcileSummary(
                desiredCount = desired.size,
                writtenNow = writtenNow,
                pendingCount = totalPending,
                dismissedCount = dismissedCount,
                newlyPendingCount = newlyPendingCount,
            )
        }
    }

    /** 用户主动点击批量创建待建闹钟。 */
    suspend fun flushPendingAlarms(activityContext: Context?): Int = withContext(ioDispatcher) {
        mutex.withLock {
            val nowEpoch = System.currentTimeMillis()
            val pending = alarmLedgerDao.getByStatus(AlarmLedgerEntity.STATUS_PENDING)
            if (pending.isEmpty()) return@withLock 0

            var flushed = 0
            for (entry in pending) {
                val isOneShot = entry.type != AlarmLedgerEntity.TYPE_WEEKLY_EARLY_EIGHT
                if (isOneShot && entry.triggerAtEpoch <= nowEpoch) {
                    alarmLedgerDao.updateStatus(entry.dedupKey, AlarmLedgerEntity.STATUS_EXPIRED)
                    continue
                }
                val plan = entry.toPlanOrNull() ?: continue
                val ok = withContext(mainDispatcher) {
                    alarmWriter.writeAlarm(plan, activityContext)
                }
                if (ok) {
                    alarmLedgerDao.upsert(
                        entry.copy(
                            status = AlarmLedgerEntity.STATUS_WRITTEN,
                            writtenAt = nowEpoch,
                        ),
                    )
                    flushed++
                }
            }
            flushed
        }
    }

    /** 用户主动创建单条闹钟到系统时钟。 */
    suspend fun createSingle(dedupKey: String, activityContext: Context?): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            val nowEpoch = System.currentTimeMillis()
            val entry = alarmLedgerDao.getAll().firstOrNull { it.dedupKey == dedupKey } ?: return@withLock false
            val isOneShot = entry.type != AlarmLedgerEntity.TYPE_WEEKLY_EARLY_EIGHT
            if (isOneShot && entry.triggerAtEpoch <= nowEpoch) {
                alarmLedgerDao.updateStatus(entry.dedupKey, AlarmLedgerEntity.STATUS_EXPIRED)
                return@withLock false
            }
            val plan = entry.toPlanOrNull() ?: return@withLock false
            val ok = withContext(mainDispatcher) {
                alarmWriter.writeAlarm(plan, activityContext)
            }
            if (ok) {
                alarmLedgerDao.upsert(
                    entry.copy(
                        status = AlarmLedgerEntity.STATUS_WRITTEN,
                        writtenAt = nowEpoch,
                    ),
                )
            }
            ok
        }
    }

    /** 用户在考试安排页按需创建考前闹钟（提前量取 max(alarmLeadMinutes, 60) 分钟，不早于 05:30）。 */
    suspend fun createExamAlarm(exam: ExamItem, activityContext: Context?): Boolean = withContext(ioDispatcher) {
        val startEpoch = exam.startAtEpoch ?: return@withContext false
        mutex.withLock {
            val nowEpoch = System.currentTimeMillis()
            if (startEpoch <= nowEpoch) return@withLock false
            val settings = settingsProvider()
            val leadMinutes = maxOf(settings.alarmLeadMinutes, 60).coerceIn(10, 180)
            val zone = java.time.ZoneId.systemDefault()
            val examStartDt = java.time.Instant.ofEpochMilli(startEpoch).atZone(zone).toLocalDateTime()
            val examDate = examStartDt.toLocalDate()
            val triggerTime = EarlyEightPlanner.computeTriggerTime(examStartDt.toLocalTime(), leadMinutes)
            val triggerAt = LocalDateTime.of(examDate, triggerTime)
            val triggerEpoch = triggerAt.atZone(zone).toInstant().toEpochMilli()
            if (triggerEpoch <= nowEpoch) return@withContext false

            val dedupKey = "exam_${exam.id.hashCode().toUInt().toString(16)}"
            val label = AlarmLabelFormatter.formatExamAlarm(examDate, exam.courseName)
            val plan = AlarmPlan(
                dedupKey = dedupKey,
                triggerAt = triggerAt,
                label = label,
                type = AlarmPlanType.EXAM_ALARM,
            )
            val ok = withContext(mainDispatcher) {
                alarmWriter.writeAlarm(plan, activityContext)
            }
            alarmLedgerDao.upsert(
                AlarmLedgerEntity(
                    dedupKey = dedupKey,
                    type = AlarmLedgerEntity.TYPE_EXAM_ALARM,
                    label = label,
                    triggerAtEpoch = triggerEpoch,
                    hour = plan.hour,
                    minute = plan.minute,
                    weekday = null,
                    writtenAt = if (ok) nowEpoch else null,
                    status = if (ok) AlarmLedgerEntity.STATUS_WRITTEN else AlarmLedgerEntity.STATUS_PENDING,
                ),
            )
            ok
        }
    }

    /** 一键重写窗口内全部闹钟（应对用户手动删改系统闹钟导致的账实不符，设计风险 R7）。 */
    suspend fun rewriteWindow(activityContext: Context?): ReconcileSummary {
        withContext(ioDispatcher) {
            mutex.withLock {
                val all = alarmLedgerDao.getAll()
                val reset = all.mapNotNull { entry ->
                    if (entry.type == AlarmLedgerEntity.TYPE_EXAM_ALARM) return@mapNotNull null
                    if (entry.status == AlarmLedgerEntity.STATUS_WRITTEN ||
                        entry.status == AlarmLedgerEntity.STATUS_DISMISSED
                    ) {
                        entry.copy(status = AlarmLedgerEntity.STATUS_PENDING)
                    } else {
                        null
                    }
                }
                if (reset.isNotEmpty()) alarmLedgerDao.upsertAll(reset)
            }
        }
        return reconcile(activityContext, writeToSystem = true)
    }

    suspend fun dismissSingle(dedupKey: String, activityContext: Context?): DismissOutcome = withContext(ioDispatcher) {
        mutex.withLock {
            val entry = alarmLedgerDao.getAll().firstOrNull { it.dedupKey == dedupKey }
                ?: return@withLock DismissOutcome.NOT_FOUND
            if (entry.status == AlarmLedgerEntity.STATUS_PENDING) {
                alarmLedgerDao.updateStatus(dedupKey, AlarmLedgerEntity.STATUS_DISMISSED)
                return@withLock DismissOutcome.SKIPPED_PENDING
            }
            if (entry.status == AlarmLedgerEntity.STATUS_WRITTEN) {
                val ok = withContext(mainDispatcher) {
                    alarmWriter.dismissAlarm(entry.label, activityContext)
                }
                alarmLedgerDao.updateStatus(dedupKey, AlarmLedgerEntity.STATUS_DISMISSED)
                return@withLock if (ok) DismissOutcome.DISMISSED_SYSTEM else DismissOutcome.DISMISSED_LEDGER_ONLY
            }
            alarmLedgerDao.updateStatus(dedupKey, AlarmLedgerEntity.STATUS_DISMISSED)
            DismissOutcome.DISMISSED_LEDGER_ONLY
        }
    }

    suspend fun dismissAllCuc(activityContext: Context? = null): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            val active = alarmLedgerDao.getAll().filter {
                it.status == AlarmLedgerEntity.STATUS_WRITTEN || it.status == AlarmLedgerEntity.STATUS_PENDING
            }
            val written = active.filter { it.status == AlarmLedgerEntity.STATUS_WRITTEN }
            val ok = if (written.isNotEmpty()) {
                withContext(mainDispatcher) {
                    var allOk = alarmWriter.dismissAllCucAlarms(activityContext)
                    for (entry in written) {
                        if (!alarmWriter.dismissAlarm(entry.label, activityContext)) {
                            allOk = false
                        }
                    }
                    allOk
                }
            } else {
                true
            }
            if (active.isNotEmpty()) {
                alarmLedgerDao.upsertAll(active.map { it.copy(status = AlarmLedgerEntity.STATUS_DISMISSED) })
            }
            ok
        }
    }

    private fun canLaunchAlarmIntentNow(activityContext: Context?): Boolean {
        if (!alarmWriter.isSystemClockAvailable()) {
            // 无系统时钟时走 AlarmManager 广播通知，不需要 Activity 上下文
            return true
        }
        return generateSequence(activityContext) { (it as? ContextWrapper)?.baseContext }
            .any { it is Activity }
    }

    private fun AlarmLedgerEntity.toPlanOrNull(): AlarmPlan? {
        val planType = AlarmPlanType.entries.firstOrNull { it.wireValue == type } ?: return null
        val triggerDateTime = java.time.Instant.ofEpochMilli(triggerAtEpoch)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDateTime()
        return AlarmPlan(
            dedupKey = dedupKey,
            triggerAt = triggerDateTime,
            label = label,
            type = planType,
            weekday = weekday,
        )
    }
}
