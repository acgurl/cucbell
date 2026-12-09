package com.acgurl.cucbell.util

import com.acgurl.cucbell.data.db.SemesterEntity
import com.acgurl.cucbell.parsing.ExamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 课表 ICS 里的考试事件测试：时间、地点、座位与兜底规则。
 */
class TimetableIcsExamTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    private val semester = SemesterEntity(
        xnxqdm = "2026-2027-1",
        name = "2026-2027-1",
        termStart = "2026-09-07",
        totalWeeks = 19,
        teachingWeeks = 17,
        isCurrent = true,
    )

    private fun epoch(day: String, time: String): Long =
        ZonedDateTime.of(LocalDate.parse(day), LocalTime.parse(time), shanghai)
            .toInstant()
            .toEpochMilli()

    private fun exam(
        id: String,
        startEpoch: Long?,
        endEpoch: Long? = null,
        room: String? = "48教201",
    ) = ExamItem(
        id = id,
        courseName = "高等数学",
        examType = "期末考试",
        room = room,
        seatNumber = "12",
        startAtEpoch = startEpoch,
        endAtEpoch = endEpoch,
    )

    @Test
    fun `exam becomes a calendar event with room and seat`() {
        val ics = TimetableIcs.build(
            semester,
            events = emptyList(),
            exams = listOf(exam("1", epoch("2026-12-20", "09:00"), epoch("2026-12-20", "11:00"))),
        )

        assertTrue(ics.contains("UID:exam-1@cucbell"))
        assertTrue(ics.contains("DTSTART:20261220T010000Z"))
        assertTrue(ics.contains("DTEND:20261220T030000Z"))
        assertTrue(ics.contains("SUMMARY:考试：高等数学"))
        assertTrue(ics.contains("LOCATION:48教201"))
        assertTrue(ics.contains("DESCRIPTION:座位 12 · 期末考试 · 由轻传（CUC Lite）导出"))
    }

    @Test
    fun `exam without an end time occupies two hours`() {
        val ics = TimetableIcs.build(
            semester,
            events = emptyList(),
            exams = listOf(exam("2", epoch("2026-12-20", "14:00"))),
        )

        assertTrue(ics.contains("DTSTART:20261220T060000Z"))
        assertTrue(ics.contains("DTEND:20261220T080000Z"))
    }

    @Test
    fun `exam without a start time is skipped and exams are sorted`() {
        val ics = TimetableIcs.build(
            semester,
            events = emptyList(),
            exams = listOf(
                exam("late", epoch("2026-12-22", "09:00")),
                exam("unscheduled", startEpoch = null),
                exam("early", epoch("2026-12-21", "09:00")),
            ),
        )

        assertEquals(2, ics.split("BEGIN:VEVENT").size - 1)
        assertFalse(ics.contains("exam-unscheduled"))
        assertTrue(ics.indexOf("exam-early") < ics.indexOf("exam-late"))
    }
}
