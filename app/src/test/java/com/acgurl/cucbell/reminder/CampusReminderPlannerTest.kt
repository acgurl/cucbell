package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.parsing.ExamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class CampusReminderPlannerTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun epoch(text: String): Long =
        LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun quietHoursCoverNightAndMorning() {
        assertTrue(CampusReminderPlanner.isQuietHour(epoch("2026-12-08T23:30:00")))
        assertTrue(CampusReminderPlanner.isQuietHour(epoch("2026-12-08T02:00:00")))
        assertTrue(CampusReminderPlanner.isQuietHour(epoch("2026-12-08T07:59:00")))
        assertFalse(CampusReminderPlanner.isQuietHour(epoch("2026-12-08T08:00:00")))
        assertFalse(CampusReminderPlanner.isQuietHour(epoch("2026-12-08T21:59:00")))
        assertTrue(CampusReminderPlanner.isQuietHour(epoch("2026-12-08T22:00:00")))
    }

    @Test
    fun dueDateAcceptsCommonOpacFormats() {
        val expected = LocalDate.of(2026, 12, 15)
        assertEquals(expected, CampusReminderPlanner.parseDueDate("2026-12-15"))
        assertEquals(expected, CampusReminderPlanner.parseDueDate("2026/12/15"))
        assertEquals(expected, CampusReminderPlanner.parseDueDate("2026-12-15 10:20:30"))
        assertEquals(expected, CampusReminderPlanner.parseDueDate("2026.12.15"))
        assertNull(CampusReminderPlanner.parseDueDate(""))
        assertNull(CampusReminderPlanner.parseDueDate("应还日期"))
    }

    @Test
    fun borrowReminderUsesThreeDayOneDayAndDueDay() {
        val moments = CampusReminderPlanner.borrowMoments(
            itemKey = "book-1",
            title = "传播学概论",
            dueDate = LocalDate.of(2026, 12, 15),
            nowEpochMillis = epoch("2026-12-08T10:00:00"),
            zone = zone,
        )
        assertEquals(3, moments.size)
        assertEquals(epoch("2026-12-12T09:00:00"), moments[0].atEpochMillis)
        assertEquals(epoch("2026-12-14T09:00:00"), moments[1].atEpochMillis)
        assertEquals(epoch("2026-12-15T09:00:00"), moments[2].atEpochMillis)
        assertTrue(moments.all { it.key.startsWith("borrow:book-1:") })
    }

    @Test
    fun borrowReminderSkipsFarPastAndPastDays() {
        val moments = CampusReminderPlanner.borrowMoments(
            itemKey = "book-2",
            title = "旧书",
            dueDate = LocalDate.of(2026, 12, 14),
            nowEpochMillis = epoch("2026-12-14T12:00:00"),
            zone = zone,
        )
        assertEquals(1, moments.size)
        assertEquals("今天到期", moments.single().body.substringAfter("旧书》").substringBefore("（"))
    }

    @Test
    fun examReminderUsesEveAndOneHourBefore() {
        val exam = ExamItem(
            id = "exam-1",
            courseName = "高等数学",
            startAtEpoch = epoch("2026-12-15T09:00:00"),
            room = "48教201",
        )
        val moments = CampusReminderPlanner.examMoments(
            exam = exam,
            nowEpochMillis = epoch("2026-12-08T10:00:00"),
            zone = zone,
        )
        assertEquals(2, moments.size)
        assertEquals(epoch("2026-12-14T20:00:00"), moments[0].atEpochMillis)
        assertEquals(epoch("2026-12-15T08:00:00"), moments[1].atEpochMillis)
        assertTrue(moments[0].body.contains("48教201"))
    }

    @Test
    fun examWithoutStartTimeProducesNoReminder() {
        val exam = ExamItem(id = "exam-2", courseName = "大学英语")
        assertTrue(
            CampusReminderPlanner.examMoments(
                exam = exam,
                nowEpochMillis = epoch("2026-12-08T10:00:00"),
                zone = zone,
            ).isEmpty(),
        )
    }

    @Test
    fun timetableFingerprintIsStableAndDetectsRoomChange() {
        val base = ClassEventEntity(
            teachingClassId = "class-1",
            xnxqdm = "2026-2027-1",
            courseName = "视听语言",
            displayName = "视听语言",
            date = "2026-12-09",
            startTime = "08:00",
            endTime = "09:35",
            startPeriod = 1,
            endPeriod = 2,
            room = "48教201",
            weekNo = 10,
            weekday = 3,
            isAdjusted = false,
        )
        val first = CampusReminderPlanner.timetableFingerprint(listOf(base))
        val second = CampusReminderPlanner.timetableFingerprint(listOf(base.copy(id = 99)))
        assertEquals(first, second)
        val moved = CampusReminderPlanner.timetableFingerprint(listOf(base.copy(room = "48教202")))
        assertNotEquals(first, moved)
    }
}