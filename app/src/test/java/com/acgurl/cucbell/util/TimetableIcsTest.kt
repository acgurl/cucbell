package com.acgurl.cucbell.util

import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.SemesterEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableIcsTest {

    private val semester = SemesterEntity(
        xnxqdm = "2026-2027-1",
        name = "2026-2027-1",
        termStart = "2026-09-07",
        totalWeeks = 19,
        teachingWeeks = 17,
        isCurrent = true,
    )

    private fun event(
        room: String? = "48教201",
        startTime: String = "08:00",
        endTime: String = "09:35",
        adjusted: Boolean = false,
    ) = ClassEventEntity(
        teachingClassId = "class-1",
        xnxqdm = "2026-2027-1",
        courseName = "视听语言",
        displayName = "视听语言",
        date = "2026-12-09",
        startTime = startTime,
        endTime = endTime,
        startPeriod = 1,
        endPeriod = 2,
        room = room,
        teacher = "陈老师",
        weekNo = 10,
        weekday = 3,
        isAdjusted = adjusted,
    )

    @Test
    fun buildsUtcEventWithRoomAndAdjustedMarker() {
        val ics = TimetableIcs.build(semester, listOf(event(adjusted = true)))
        assertTrue(ics.startsWith("BEGIN:VCALENDAR"))
        assertTrue(ics.contains("DTSTART:20261209T000000Z"))
        assertTrue(ics.contains("DTEND:20261209T013500Z"))
        assertTrue(ics.contains("SUMMARY:视听语言（调课）"))
        assertTrue(ics.contains("LOCATION:48教201"))
        assertTrue(ics.endsWith("END:VCALENDAR\r\n"))
    }

    @Test
    fun skipsInvalidTimesInsteadOfCrashing() {
        val ics = TimetableIcs.build(semester, listOf(event(startTime = "not-a-time")))
        assertFalse(ics.contains("BEGIN:VEVENT"))
        assertTrue(ics.contains("END:VCALENDAR"))
    }

    @Test
    fun escapesRfc5545SpecialCharacters() {
        assertEquals("a\\,b\\;c\\\\d\\ne", TimetableIcs.escape("a,b;c\\d\ne"))
    }
}