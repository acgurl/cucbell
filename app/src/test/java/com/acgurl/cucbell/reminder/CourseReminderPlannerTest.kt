package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.ClassEventEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 课程提醒任务展开测试：课前 / 上课中 / 下课三段的触发时刻与过滤规则。
 */
class CourseReminderPlannerTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")
    private val minuteMs = 60_000L

    private fun epoch(day: String, time: String): Long =
        ZonedDateTime.of(LocalDate.parse(day), LocalTime.parse(time), shanghai)
            .toInstant()
            .toEpochMilli()

    private fun event(id: Long = 42L, day: String = "2026-12-08", start: String = "08:00", end: String = "09:40") =
        ClassEventEntity(
            id = id,
            teachingClassId = "TC-$id",
            xnxqdm = "2026-2027-1",
            courseName = "视听语言",
            displayName = "视听语言",
            date = day,
            startTime = start,
            endTime = end,
            startPeriod = 1,
            endPeriod = 2,
            weekNo = 12,
            weekday = 2,
            isAdjusted = false,
        )

    @Test
    fun `upcoming class yields lead start and end tasks in order`() {
        val now = epoch("2026-12-08", "07:00")
        val tasks = CourseReminderPlanner.plan(
            events = listOf(event()),
            nowEpoch = now,
            leadMinutes = 10,
            windowEndEpoch = now + 3L * 24 * 60 * minuteMs,
            zoneId = shanghai,
        )

        assertEquals(3, tasks.size)
        assertEquals(CourseReminderStage.LEAD, tasks[0].stage)
        assertEquals(epoch("2026-12-08", "07:50"), tasks[0].triggerAtEpoch)
        assertEquals(CourseReminderStage.START, tasks[1].stage)
        assertEquals(epoch("2026-12-08", "08:00"), tasks[1].triggerAtEpoch)
        assertEquals(CourseReminderStage.END, tasks[2].stage)
        assertEquals(epoch("2026-12-08", "09:40"), tasks[2].triggerAtEpoch)
    }

    @Test
    fun `class already started only gets ongoing and end tasks`() {
        val now = epoch("2026-12-08", "08:10")
        val tasks = CourseReminderPlanner.plan(
            events = listOf(event()),
            nowEpoch = now,
            leadMinutes = 10,
            windowEndEpoch = now + 3L * 24 * 60 * minuteMs,
            zoneId = shanghai,
        )

        assertEquals(2, tasks.size)
        assertEquals(CourseReminderStage.START, tasks[0].stage)
        assertEquals(now, tasks[0].triggerAtEpoch)
        assertEquals(CourseReminderStage.END, tasks[1].stage)
    }

    @Test
    fun `finished class is pruned`() {
        val now = epoch("2026-12-08", "10:00")
        val tasks = CourseReminderPlanner.plan(
            events = listOf(event()),
            nowEpoch = now,
            leadMinutes = 10,
            windowEndEpoch = now + 3L * 24 * 60 * minuteMs,
            zoneId = shanghai,
        )
        assertTrue(tasks.isEmpty())
    }

    @Test
    fun `class outside window is not scheduled`() {
        val now = epoch("2026-12-08", "07:00")
        val tasks = CourseReminderPlanner.plan(
            events = listOf(event(day = "2026-12-20")),
            nowEpoch = now,
            leadMinutes = 10,
            windowEndEpoch = now + 3L * 24 * 60 * minuteMs,
            zoneId = shanghai,
        )
        assertTrue(tasks.isEmpty())
    }

    @Test
    fun `past lead trigger is clamped to now for catch up`() {
        val now = epoch("2026-12-08", "07:55")
        val tasks = CourseReminderPlanner.plan(
            events = listOf(event()),
            nowEpoch = now,
            leadMinutes = 10,
            windowEndEpoch = now + 3L * 24 * 60 * minuteMs,
            zoneId = shanghai,
        )
        assertEquals(now, tasks.first { it.stage == CourseReminderStage.LEAD }.triggerAtEpoch)
    }
}