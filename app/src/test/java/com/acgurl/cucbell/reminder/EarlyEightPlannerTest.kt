package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.AlarmLedgerEntity
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.data.settings.AlarmMode
import com.acgurl.cucbell.data.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 早八闹钟规划器与差量算法测试（设计 §6.2 / §6.5 / §11.1）。
 */
class EarlyEightPlannerTest {

    private fun event(
        date: String,
        startTime: String,
        courseName: String = "视听语言",
        weekday: Int = 1,
    ) = ClassEventEntity(
        teachingClassId = "TC_$courseName",
        xnxqdm = "2026-2027-1",
        courseCode = "C1",
        courseName = courseName,
        displayName = courseName,
        date = date,
        startTime = startTime,
        endTime = "09:40",
        startPeriod = 1,
        endPeriod = 2,
        room = "48教",
        teacher = "老师",
        weekNo = 13,
        weekday = weekday,
        isAdjusted = false,
    )

    @Test
    fun `threshold boundary includes 0800 and 0900, excludes 0905`() {
        val now = LocalDateTime.of(2026, 12, 3, 6, 0)
        val events = listOf(
            event("2026-12-04", "08:00", "早八课"),
            event("2026-12-05", "09:00", "九点边界"),
            event("2026-12-06", "09:05", "九点零五"),
        )
        val plans = EarlyEightPlanner.plan(
            events = events,
            termEvents = events,
            todos = emptyList(),
            settings = AppSettings(alarmThresholdTime = "09:00", alarmLeadMinutes = 45, alarmWindowDays = 7),
            now = now,
        )

        assertEquals(2, plans.size)
        assertEquals("ee_20261204", plans[0].dedupKey)
        assertEquals(LocalTime.of(7, 15), plans[0].triggerAt.toLocalTime())
        assertEquals("ee_20261205", plans[1].dedupKey)
        assertEquals(LocalTime.of(8, 15), plans[1].triggerAt.toLocalTime())
    }

    @Test
    fun `lead time clamps to 0530 floor and minus 10min ceiling`() {
        assertEquals(LocalTime.of(5, 30), EarlyEightPlanner.computeTriggerTime(LocalTime.of(6, 0), 60))
        assertEquals(LocalTime.of(7, 50), EarlyEightPlanner.computeTriggerTime(LocalTime.of(8, 0), 5))
        assertEquals(LocalTime.of(7, 15), EarlyEightPlanner.computeTriggerTime(LocalTime.of(8, 0), 45))
    }

    @Test
    fun `label formatter truncates to 8 chars and removes control chars`() {
        val label = AlarmLabelFormatter.formatEarlyEight(
            LocalDate.of(2026, 12, 8),
            "习近平新时代中国特色社会主义思想概论\n",
        )
        assertEquals("[CUC]12-08早八 习近平新时代中国", label)
        assertEquals("[CUC]早八·每周一", AlarmLabelFormatter.formatWeeklyEarlyEight(1))
        assertEquals("[CUC]待办12-05 期末作业提交提醒", AlarmLabelFormatter.formatTodoAlarm(LocalDate.of(2026, 12, 5), "期末作业提交提醒加长"))
    }

    @Test
    fun `computeDiff handles add, reuse, time update, and stale dismiss`() {
        val zone = ZoneId.systemDefault()
        val nowDt = LocalDateTime.of(2026, 12, 3, 12, 0)
        val nowEpoch = nowDt.atZone(zone).toInstant().toEpochMilli()

        val planReuse = AlarmPlan(
            dedupKey = "ee_20261204",
            triggerAt = LocalDateTime.of(2026, 12, 4, 7, 15),
            label = "[CUC]12-04早八 高等数学",
            type = AlarmPlanType.EARLY_EIGHT,
        )
        val planChanged = AlarmPlan(
            dedupKey = "ee_20261205",
            triggerAt = LocalDateTime.of(2026, 12, 5, 7, 30),
            label = "[CUC]12-05早八 线性代数",
            type = AlarmPlanType.EARLY_EIGHT,
        )
        val planNew = AlarmPlan(
            dedupKey = "ee_20261206",
            triggerAt = LocalDateTime.of(2026, 12, 6, 7, 15),
            label = "[CUC]12-06早八 大学物理",
            type = AlarmPlanType.EARLY_EIGHT,
        )

        val existing = listOf(
            // 一致，应复用
            AlarmLedgerEntity(
                dedupKey = "ee_20261204",
                type = AlarmLedgerEntity.TYPE_EARLY_EIGHT,
                label = "[CUC]12-04早八 高等数学",
                triggerAtEpoch = planReuse.triggerEpochMillis(zone),
                hour = 7,
                minute = 15,
                status = AlarmLedgerEntity.STATUS_WRITTEN,
            ),
            // 时刻变了，应先删旧再写新
            AlarmLedgerEntity(
                dedupKey = "ee_20261205",
                type = AlarmLedgerEntity.TYPE_EARLY_EIGHT,
                label = "[CUC]12-05早八 线性代数",
                triggerAtEpoch = LocalDateTime.of(2026, 12, 5, 7, 15).atZone(zone).toInstant().toEpochMilli(),
                hour = 7,
                minute = 15,
                status = AlarmLedgerEntity.STATUS_WRITTEN,
            ),
            // 课程取消，未来闹钟应被解除
            AlarmLedgerEntity(
                dedupKey = "ee_20261207",
                type = AlarmLedgerEntity.TYPE_EARLY_EIGHT,
                label = "[CUC]12-07早八 已停课",
                triggerAtEpoch = LocalDateTime.of(2026, 12, 7, 7, 15).atZone(zone).toInstant().toEpochMilli(),
                hour = 7,
                minute = 15,
                status = AlarmLedgerEntity.STATUS_WRITTEN,
            ),
            // 已过 48 小时，应置 EXPIRED 且不发系统解除
            AlarmLedgerEntity(
                dedupKey = "ee_20261130",
                type = AlarmLedgerEntity.TYPE_EARLY_EIGHT,
                label = "[CUC]11-30早八 历史课",
                triggerAtEpoch = nowEpoch - 50L * 3_600_000L,
                hour = 7,
                minute = 15,
                status = AlarmLedgerEntity.STATUS_WRITTEN,
            ),
        )

        val diff = EarlyEightPlanner.computeDiff(
            desired = listOf(planReuse, planChanged, planNew),
            existingLedger = existing,
            nowEpoch = nowEpoch,
            mode = AlarmMode.ROLLING,
            zoneId = zone,
        )

        assertEquals(setOf("ee_20261205", "ee_20261206"), diff.toWrite.map { it.dedupKey }.toSet())
        assertEquals(setOf("ee_20261205", "ee_20261207"), diff.toDismiss.map { it.dedupKey }.toSet())
        assertEquals(listOf("ee_20261130"), diff.toExpireKeys)
    }

    @Test
    fun `important todo alarm grade creates 1h prior alarm when enabled`() {
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.of(2026, 12, 3, 12, 0)
        val dueEpoch = LocalDateTime.of(2026, 12, 4, 22, 0).atZone(zone).toInstant().toEpochMilli()

        val todos = listOf(
            TodoEntity(id = 10L, title = "重要大作业", endAtEpoch = dueEpoch, isImportant = true, lastSeenAt = 0L),
            TodoEntity(id = 11L, title = "普通作业", endAtEpoch = dueEpoch, isImportant = false, lastSeenAt = 0L),
        )

        val plans = EarlyEightPlanner.plan(
            events = emptyList(),
            termEvents = emptyList(),
            todos = todos,
            settings = AppSettings(todoAlarmGrade = true),
            now = now,
            zoneId = zone,
        )

        assertEquals(1, plans.size)
        assertEquals("todo_10_1h", plans.first().dedupKey)
        assertEquals(LocalDateTime.of(2026, 12, 4, 21, 0), plans.first().triggerAt)
        assertTrue(plans.first().label.startsWith("[CUC]待办12-04 "))
    }

    @Test
    fun `computeDiff removes obsolete pending entries instead of dismissing system alarms`() {
        val zone = ZoneId.systemDefault()
        val nowEpoch = LocalDateTime.of(2026, 12, 3, 12, 0).atZone(zone).toInstant().toEpochMilli()

        val stalePending = AlarmLedgerEntity(
            dedupKey = "ee_20261204",
            type = AlarmLedgerEntity.TYPE_EARLY_EIGHT,
            label = "[CUC]12-04早八 已被取消",
            triggerAtEpoch = LocalDateTime.of(2026, 12, 4, 7, 15).atZone(zone).toInstant().toEpochMilli(),
            hour = 7,
            minute = 15,
            status = AlarmLedgerEntity.STATUS_PENDING,
        )

        val diff = EarlyEightPlanner.computeDiff(
            desired = emptyList(),
            existingLedger = listOf(stalePending),
            nowEpoch = nowEpoch,
            mode = AlarmMode.ROLLING,
            zoneId = zone,
        )

        assertTrue(diff.toDismiss.isEmpty())
        assertTrue(diff.toExpireKeys.isEmpty())
        assertEquals(listOf("ee_20261204"), diff.toRemovePendingKeys)
    }

    @Test
    fun `computeDiff preserves dismissed status until schedule changes`() {
        val zone = ZoneId.systemDefault()
        val nowEpoch = LocalDateTime.of(2026, 12, 3, 12, 0).atZone(zone).toInstant().toEpochMilli()
        val samePlan = AlarmPlan(
            dedupKey = "ee_20261204",
            triggerAt = LocalDateTime.of(2026, 12, 4, 7, 15),
            label = "[CUC]12-04早八 高等数学",
            type = AlarmPlanType.EARLY_EIGHT,
        )
        val dismissedSame = AlarmLedgerEntity(
            dedupKey = "ee_20261204",
            type = AlarmLedgerEntity.TYPE_EARLY_EIGHT,
            label = "[CUC]12-04早八 高等数学",
            triggerAtEpoch = samePlan.triggerEpochMillis(zone),
            hour = 7,
            minute = 15,
            status = AlarmLedgerEntity.STATUS_DISMISSED,
        )

        val diffSame = EarlyEightPlanner.computeDiff(
            desired = listOf(samePlan),
            existingLedger = listOf(dismissedSame),
            nowEpoch = nowEpoch,
            mode = AlarmMode.ROLLING,
            zoneId = zone,
        )
        assertTrue(diffSame.toWrite.isEmpty())

        val changedPlan = samePlan.copy(triggerAt = LocalDateTime.of(2026, 12, 4, 7, 30))
        val diffChanged = EarlyEightPlanner.computeDiff(
            desired = listOf(changedPlan),
            existingLedger = listOf(dismissedSame),
            nowEpoch = nowEpoch,
            mode = AlarmMode.ROLLING,
            zoneId = zone,
        )
        assertEquals(listOf(changedPlan), diffChanged.toWrite)
    }

    @Test
    fun `computeDiff never auto-dismisses manual exam alarms while still expiring after 48h`() {
        val zone = ZoneId.systemDefault()
        val nowDt = LocalDateTime.of(2026, 12, 3, 12, 0)
        val nowEpoch = nowDt.atZone(zone).toInstant().toEpochMilli()

        val futureExamAlarm = AlarmLedgerEntity(
            dedupKey = "exam_abc123",
            type = AlarmLedgerEntity.TYPE_EXAM_ALARM,
            label = AlarmLabelFormatter.formatExamAlarm(LocalDate.of(2026, 12, 20), "视听语言"),
            triggerAtEpoch = LocalDateTime.of(2026, 12, 20, 8, 0).atZone(zone).toInstant().toEpochMilli(),
            hour = 8,
            minute = 0,
            status = AlarmLedgerEntity.STATUS_WRITTEN,
        )
        val oldExamAlarm = AlarmLedgerEntity(
            dedupKey = "exam_old",
            type = AlarmLedgerEntity.TYPE_EXAM_ALARM,
            label = "[CUC]考试11-28 旧考试",
            triggerAtEpoch = LocalDateTime.of(2026, 11, 28, 8, 0).atZone(zone).toInstant().toEpochMilli(),
            hour = 8,
            minute = 0,
            status = AlarmLedgerEntity.STATUS_WRITTEN,
        )
        val pendingFutureExamAlarm = AlarmLedgerEntity(
            dedupKey = "exam_pending",
            type = AlarmLedgerEntity.TYPE_EXAM_ALARM,
            label = "[CUC]考试12-22 传播学",
            triggerAtEpoch = LocalDateTime.of(2026, 12, 22, 8, 0).atZone(zone).toInstant().toEpochMilli(),
            hour = 8,
            minute = 0,
            status = AlarmLedgerEntity.STATUS_PENDING,
        )

        val diff = EarlyEightPlanner.computeDiff(
            desired = emptyList(),
            existingLedger = listOf(futureExamAlarm, oldExamAlarm, pendingFutureExamAlarm),
            nowEpoch = nowEpoch,
            mode = AlarmMode.ROLLING,
            zoneId = zone,
        )

        assertTrue(diff.toDismiss.isEmpty())
        assertTrue(diff.toRemovePendingKeys.isEmpty())
        assertEquals(listOf("exam_old"), diff.toExpireKeys)
    }
}
