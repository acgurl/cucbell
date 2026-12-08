package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.ClassEventEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 课程灵动岛/实况小窗通知规格测试。
 */
class CourseLiveNotificationSpecTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")
    private val minuteMs = 60_000L

    private fun epoch(day: String, time: String): Long =
        ZonedDateTime.of(LocalDate.parse(day), LocalTime.parse(time), shanghai)
            .toInstant()
            .toEpochMilli()

    private fun event(
        start: String = "08:00",
        end: String = "09:40",
        room: String? = "1教101",
        teacher: String? = "王老师",
    ): ClassEventEntity = ClassEventEntity(
        id = 42L,
        teachingClassId = "TC-42",
        xnxqdm = "2026-2027-1",
        courseCode = "CUC101",
        courseName = "视听语言",
        displayName = "视听语言",
        date = "2026-12-08",
        startTime = start,
        endTime = end,
        startPeriod = 1,
        endPeriod = 2,
        room = room,
        teacher = teacher,
        weekNo = 12,
        weekday = 2,
        isAdjusted = false,
    )

    @Test
    fun `notificationId stays in reserved range and is stable`() {
        val ids = listOf(1L, 42L, 999_999L, -1L)
        for (id in ids) {
            val nid = CourseLiveNotificationFormatter.notificationIdForEvent(id)
            assertTrue(nid >= CourseLiveNotificationFormatter.LIVE_NOTIFICATION_ID_BASE)
            assertTrue(
                nid < CourseLiveNotificationFormatter.LIVE_NOTIFICATION_ID_BASE +
                    CourseLiveNotificationFormatter.LIVE_NOTIFICATION_ID_SPAN,
            )
        }
        assertEquals(
            CourseLiveNotificationFormatter.notificationIdForEvent(42L),
            CourseLiveNotificationFormatter.notificationIdForEvent(42L),
        )
    }

    @Test
    fun `lead spec counts down to class start with room and progress`() {
        val startAt = epoch("2026-12-08", "08:00")
        val now = startAt - 10L * minuteMs
        val spec = CourseLiveNotificationFormatter.buildLeadSpec(event(), leadMinutes = 10, nowEpoch = now, zoneId = shanghai)

        assertNotNull(spec)
        requireNotNull(spec)
        assertEquals(CourseReminderStage.LEAD, spec.stage)
        assertEquals("视听语言 · 08:00 上课", spec.title)
        assertEquals("还有 10 分钟 · 1教101", spec.contentText)
        assertEquals("1教101", spec.subText)
        assertEquals(startAt, spec.countdownToEpoch)
        assertEquals(0, spec.progress)
        assertEquals(42L, spec.eventId)
    }

    @Test
    fun `lead progress grows to 100 near class start`() {
        val startAt = epoch("2026-12-08", "08:00")
        assertEquals(
            50,
            CourseLiveNotificationFormatter.progressTowardStart(
                nowEpoch = startAt - 5L * minuteMs,
                startAtEpoch = startAt,
                leadMinutes = 10,
            ),
        )
        assertEquals(
            100,
            CourseLiveNotificationFormatter.progressTowardStart(
                nowEpoch = startAt,
                startAtEpoch = startAt,
                leadMinutes = 10,
            ),
        )
    }

    @Test
    fun `ongoing spec counts down to class end`() {
        val startAt = epoch("2026-12-08", "08:00")
        val endAt = epoch("2026-12-08", "09:40")
        val spec = CourseLiveNotificationFormatter.buildOngoingSpec(
            event(),
            nowEpoch = startAt + 10L * minuteMs,
            zoneId = shanghai,
        )

        assertNotNull(spec)
        requireNotNull(spec)
        assertEquals(CourseReminderStage.START, spec.stage)
        assertEquals("视听语言 · 正在上课", spec.title)
        assertEquals("08:00–09:40 · 1教101", spec.contentText)
        assertEquals(endAt, spec.countdownToEpoch)
        assertEquals(10, spec.progress)
    }

    @Test
    fun `specs are null outside the class lifecycle`() {
        val startAt = epoch("2026-12-08", "08:00")
        assertNull(
            CourseLiveNotificationFormatter.buildLeadSpec(
                event(),
                leadMinutes = 10,
                nowEpoch = startAt,
                zoneId = shanghai,
            ),
        )
        assertNull(
            CourseLiveNotificationFormatter.buildOngoingSpec(
                event(),
                nowEpoch = startAt - minuteMs,
                zoneId = shanghai,
            ),
        )
        assertNull(
            CourseLiveNotificationFormatter.buildOngoingSpec(
                event(start = "09:40", end = "09:40"),
                nowEpoch = startAt,
                zoneId = shanghai,
            ),
        )
    }
}