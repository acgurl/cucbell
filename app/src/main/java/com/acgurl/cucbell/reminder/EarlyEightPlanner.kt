package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.AlarmLedgerEntity
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.data.settings.AlarmMode
import com.acgurl.cucbell.data.settings.AppSettings
import com.acgurl.cucbell.util.Dates
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 统一提醒计划模型（设计 §6.1）。
 */
enum class AlarmPlanType(val wireValue: String) {
    EARLY_EIGHT(AlarmLedgerEntity.TYPE_EARLY_EIGHT),
    WEEKLY_EARLY_EIGHT(AlarmLedgerEntity.TYPE_WEEKLY_EARLY_EIGHT),
    TODO_ALARM(AlarmLedgerEntity.TYPE_TODO_ALARM),
    EXAM_ALARM(AlarmLedgerEntity.TYPE_EXAM_ALARM),
}

data class AlarmPlan(
    val dedupKey: String,
    val triggerAt: LocalDateTime,
    val label: String,
    val type: AlarmPlanType,
    val weekday: Int? = null,
) {
    val hour: Int get() = triggerAt.hour
    val minute: Int get() = triggerAt.minute

    fun triggerEpochMillis(zoneId: ZoneId = ZoneId.systemDefault()): Long =
        triggerAt.atZone(zoneId).toInstant().toEpochMilli()
}

data class AlarmDiffResult(
    val toWrite: List<AlarmPlan>,
    val toDismiss: List<AlarmLedgerEntity>,
    val toExpireKeys: List<String>,
    val toRemovePendingKeys: List<String> = emptyList(),
)

/**
 * 早八与重要待办闹钟规划器（纯函数，设计 §6.2 / §6.5 / §6.6 / §11.1）。
 */
object EarlyEightPlanner {

    private val FLOOR_TIME: LocalTime = LocalTime.of(5, 30)
    private val KEY_DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
    private const val HOUSEKEEPING_AGE_MILLIS = 48L * 3_600_000L

    /**
     * 计算当前所需的全部闹钟计划（策略 A 滚动一次性 或 策略 B 每周循环 + 可选重要待办闹钟级）。
     */
    fun plan(
        events: List<ClassEventEntity>,
        termEvents: List<ClassEventEntity>,
        todos: List<TodoEntity>,
        settings: AppSettings,
        now: LocalDateTime = LocalDateTime.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<AlarmPlan> {
        val threshold = Dates.parseLocalTime(settings.alarmThresholdTime) ?: LocalTime.of(9, 0)
        val leadMinutes = settings.alarmLeadMinutes.coerceIn(10, 120)
        val plans = mutableListOf<AlarmPlan>()

        when (settings.alarmMode) {
            AlarmMode.ROLLING -> {
                val today = now.toLocalDate()
                val windowDays = settings.alarmWindowDays.coerceIn(1, 14)
                val eventsByDate = events.groupBy { it.date }
                for (offset in 0 until windowDays) {
                    val date = today.plusDays(offset.toLong())
                    val dateStr = Dates.format(date)
                    val dayEvents = eventsByDate[dateStr].orEmpty()
                    val earliest = dayEvents.mapNotNull { ev ->
                        Dates.parseLocalTime(ev.startTime)?.let { it to ev }
                    }.minByOrNull { it.first } ?: continue

                    val (firstStart, firstEvent) = earliest
                    if (firstStart.isAfter(threshold)) continue

                    val triggerTime = computeTriggerTime(firstStart, leadMinutes)
                    val triggerAt = LocalDateTime.of(date, triggerTime)
                    if (!triggerAt.isAfter(now)) continue

                    plans.add(
                        AlarmPlan(
                            dedupKey = "ee_${date.format(KEY_DATE_FORMAT)}",
                            triggerAt = triggerAt,
                            label = AlarmLabelFormatter.formatEarlyEight(date, firstEvent.courseName),
                            type = AlarmPlanType.EARLY_EIGHT,
                        ),
                    )
                }
            }
            AlarmMode.WEEKLY -> {
                val today = now.toLocalDate()
                val source = termEvents.ifEmpty { events }
                val eventsByWeekday = source.groupBy { it.weekday }
                for (weekday in 1..7) {
                    val dayEvents = eventsByWeekday[weekday].orEmpty()
                    val earliest = dayEvents.mapNotNull { ev ->
                        Dates.parseLocalTime(ev.startTime)?.let { it to ev }
                    }.minByOrNull { it.first } ?: continue

                    val (firstStart, _) = earliest
                    if (firstStart.isAfter(threshold)) continue

                    val triggerTime = computeTriggerTime(firstStart, leadMinutes)
                    val triggerAt = nextWeekdayDateTime(today, now, weekday, triggerTime)
                    plans.add(
                        AlarmPlan(
                            dedupKey = "ee_weekly_$weekday",
                            triggerAt = triggerAt,
                            label = AlarmLabelFormatter.formatWeeklyEarlyEight(weekday),
                            type = AlarmPlanType.WEEKLY_EARLY_EIGHT,
                            weekday = weekday,
                        ),
                    )
                }
            }
        }

        if (settings.todoAlarmGrade) {
            val nowInstant = now.atZone(zoneId).toInstant()
            for (todo in todos) {
                if (!todo.isImportant) continue
                val endEpoch = todo.endAtEpoch ?: continue
                val dueInstant = Instant.ofEpochMilli(endEpoch)
                val triggerInstant = dueInstant.minusSeconds(3600L)
                if (!triggerInstant.isAfter(nowInstant)) continue
                val triggerAt = LocalDateTime.ofInstant(triggerInstant, zoneId)
                val dueDate = LocalDateTime.ofInstant(dueInstant, zoneId).toLocalDate()
                plans.add(
                    AlarmPlan(
                        dedupKey = "todo_${todo.id}_1h",
                        triggerAt = triggerAt,
                        label = AlarmLabelFormatter.formatTodoAlarm(dueDate, todo.title),
                        type = AlarmPlanType.TODO_ALARM,
                    ),
                )
            }
        }

        return plans.sortedBy { it.triggerAt }
    }

    /**
     * 提前量保护约束（设计 §6.2）：
     * - 不早于 05:30；
     * - 不晚于 first.start - 10min。
     */
    internal fun computeTriggerTime(firstStart: LocalTime, leadMinutes: Int): LocalTime {
        val raw = firstStart.minusMinutes(leadMinutes.toLong())
        val maxAllowed = firstStart.minusMinutes(10L)
        if (maxAllowed.isBefore(FLOOR_TIME)) return maxAllowed
        return when {
            raw.isBefore(FLOOR_TIME) -> FLOOR_TIME
            raw.isAfter(maxAllowed) -> maxAllowed
            else -> raw
        }
    }

    private fun nextWeekdayDateTime(
        today: LocalDate,
        now: LocalDateTime,
        targetWeekday: Int,
        triggerTime: LocalTime,
    ): LocalDateTime {
        val todayWeekday = today.dayOfWeek.value
        var delta = (targetWeekday - todayWeekday + 7) % 7
        var candidate = LocalDateTime.of(today.plusDays(delta.toLong()), triggerTime)
        if (!candidate.isAfter(now)) {
            delta += 7
            candidate = LocalDateTime.of(today.plusDays(delta.toLong()), triggerTime)
        }
        return candidate
    }

    /**
     * 闹钟台账差量算法（设计 §6.5）：
     * - 策略 A 与待办闹钟级按 desired vs written 精确增/删/更新；
     * - 策略 B 仅在首次缺失或参数变更时补写，不因周课表局部变更误清理；模式切换时清理旧模式闹钟；
     * - 过期 > 48h 的一次性记录置 EXPIRED（纯记账，不触发系统调用）。
     */
    fun computeDiff(
        desired: List<AlarmPlan>,
        existingLedger: List<AlarmLedgerEntity>,
        nowEpoch: Long = System.currentTimeMillis(),
        mode: AlarmMode = AlarmMode.ROLLING,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): AlarmDiffResult {
        val desiredByKey = desired.associateBy { it.dedupKey }
        val existingByKey = existingLedger.associateBy { it.dedupKey }

        val toWrite = mutableListOf<AlarmPlan>()
        val toDismiss = mutableListOf<AlarmLedgerEntity>()
        val toExpireKeys = mutableListOf<String>()
        val toRemovePendingKeys = mutableListOf<String>()

        fun sameSchedule(existing: AlarmLedgerEntity, plan: AlarmPlan, targetEpoch: Long): Boolean =
            existing.hour == plan.hour &&
                existing.minute == plan.minute &&
                existing.label == plan.label &&
                existing.weekday == plan.weekday &&
                (plan.type == AlarmPlanType.WEEKLY_EARLY_EIGHT || existing.triggerAtEpoch == targetEpoch)

        for (plan in desired) {
            val existing = existingByKey[plan.dedupKey]
            val targetEpoch = plan.triggerEpochMillis(zoneId)
            val matchesSchedule = existing != null && sameSchedule(existing, plan, targetEpoch)
            val alreadyHandled = matchesSchedule && (
                existing.status == AlarmLedgerEntity.STATUS_WRITTEN ||
                    existing.status == AlarmLedgerEntity.STATUS_DISMISSED
                )

            if (!alreadyHandled) {
                if (existing != null &&
                    existing.status == AlarmLedgerEntity.STATUS_WRITTEN &&
                    (existing.label != plan.label || existing.hour != plan.hour || existing.minute != plan.minute)
                ) {
                    toDismiss.add(existing)
                }
                toWrite.add(plan)
            }
        }

        for (entry in existingLedger) {
            val isOneShot = entry.type != AlarmLedgerEntity.TYPE_WEEKLY_EARLY_EIGHT
            val pastDueMillis = nowEpoch - entry.triggerAtEpoch

            if (entry.status == AlarmLedgerEntity.STATUS_PENDING) {
                if (entry.type == AlarmLedgerEntity.TYPE_EXAM_ALARM) {
                    if (pastDueMillis >= HOUSEKEEPING_AGE_MILLIS) {
                        toExpireKeys.add(entry.dedupKey)
                    }
                } else if (entry.dedupKey !in desiredByKey) {
                    toRemovePendingKeys.add(entry.dedupKey)
                }
                continue
            }

            if (entry.status == AlarmLedgerEntity.STATUS_WRITTEN && isOneShot && pastDueMillis >= HOUSEKEEPING_AGE_MILLIS) {
                toExpireKeys.add(entry.dedupKey)
                continue
            }

            if (entry.status == AlarmLedgerEntity.STATUS_WRITTEN && entry.dedupKey !in desiredByKey) {
                when (entry.type) {
                    AlarmLedgerEntity.TYPE_WEEKLY_EARLY_EIGHT -> {
                        if (mode == AlarmMode.ROLLING) {
                            toDismiss.add(entry)
                        }
                    }
                    AlarmLedgerEntity.TYPE_EARLY_EIGHT -> {
                        if (entry.triggerAtEpoch > nowEpoch) {
                            toDismiss.add(entry)
                        }
                    }
                    AlarmLedgerEntity.TYPE_TODO_ALARM -> {
                        if (entry.triggerAtEpoch > nowEpoch) {
                            toDismiss.add(entry)
                        }
                    }
                    AlarmLedgerEntity.TYPE_EXAM_ALARM -> {
                        // 手动按需创建的考试闹钟不在早八规划集合内，绝不自动误删，仅走 48h 过期逻辑
                    }
                }
            }
        }

        return AlarmDiffResult(
            toWrite = toWrite,
            toDismiss = toDismiss.distinctBy { it.dedupKey },
            toExpireKeys = toExpireKeys.distinct(),
            toRemovePendingKeys = toRemovePendingKeys.distinct(),
        )
    }
}
