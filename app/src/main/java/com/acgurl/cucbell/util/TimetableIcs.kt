package com.acgurl.cucbell.util

import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.SemesterEntity
import com.acgurl.cucbell.parsing.ExamItem
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 课表 ICS 生成（纯函数）：把已落库的课程事件导成可导入系统日历的 `.ics`。
 *
 * 用 UTC 时间而非 TZID，避免部分日历 App 缺少 VTIMEZONE 时把时间导错。
 */
object TimetableIcs {

    private val CUC_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
    private val UTC_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val STAMP_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

    /** 考试缺结束时间时的占位时长。 */
    private const val DEFAULT_EXAM_SECONDS = 2L * 60L * 60L

    fun build(
        semester: SemesterEntity?,
        events: List<ClassEventEntity>,
        exams: List<ExamItem> = emptyList(),
    ): String {
        val now = STAMP_FORMAT.format(Instant.now())
        val calendarName = semester?.name?.takeIf { it.isNotBlank() } ?: semester?.xnxqdm ?: "课表"
        val lines = mutableListOf(
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//CUC Lite//Timetable//ZH",
            "CALSCALE:GREGORIAN",
            "METHOD:PUBLISH",
            "X-WR-CALNAME:${escape(calendarName)}",
            "X-WR-TIMEZONE:Asia/Shanghai",
        )
        events.sortedWith(compareBy({ it.date }, { it.startTime }, { it.startPeriod }))
            .forEach { event ->
                val start = eventStart(event) ?: return@forEach
                val end = eventEnd(event) ?: return@forEach
                if (end.isBefore(start) || end == start) return@forEach
                lines += "BEGIN:VEVENT"
                lines += "UID:${escape(eventUid(event))}"
                lines += "DTSTAMP:$now"
                lines += "DTSTART:${UTC_FORMAT.format(start)}"
                lines += "DTEND:${UTC_FORMAT.format(end)}"
                lines += "SUMMARY:${escape(eventSummary(event))}"
                event.room?.takeIf { it.isNotBlank() }?.let {
                    lines += "LOCATION:${escape(it)}"
                }
                lines += "DESCRIPTION:${escape(eventDescription(event))}"
                lines += "END:VEVENT"
            }
        // 考试接在课程后面：导入日历后，考场和座位号与课程在同一张表里
        exams
            .mapNotNull { exam -> exam.startAtEpoch?.let { Instant.ofEpochMilli(it) to exam } }
            .sortedBy { (start, _) -> start }
            .forEach { (start, exam) ->
                // 上游没给考试时长时按 2 小时占位，至少保证日历里是一段可见的块
                val end = exam.endAtEpoch
                    ?.let { Instant.ofEpochMilli(it) }
                    ?.takeIf { it.isAfter(start) }
                    ?: start.plusSeconds(DEFAULT_EXAM_SECONDS)
                lines += "BEGIN:VEVENT"
                lines += "UID:${escape("exam-${exam.id}@cucbell")}"
                lines += "DTSTAMP:$now"
                lines += "DTSTART:${UTC_FORMAT.format(start)}"
                lines += "DTEND:${UTC_FORMAT.format(end)}"
                lines += "SUMMARY:${escape("考试：${exam.courseName}")}"
                exam.room?.takeIf { it.isNotBlank() }?.let {
                    lines += "LOCATION:${escape(it)}"
                }
                val description = listOfNotNull(
                    exam.seatNumber?.takeIf { it.isNotBlank() }?.let { "座位 $it" },
                    exam.examType?.takeIf { it.isNotBlank() },
                    "由轻传（CUC Lite）导出",
                ).joinToString(" · ")
                lines += "DESCRIPTION:${escape(description)}"
                lines += "END:VEVENT"
            }
        lines += "END:VCALENDAR"
        return lines.joinToString("\r\n", postfix = "\r\n") { fold(it) }
    }

    /** RFC 5545 行折叠：按 UTF-8 字节数不超过 75，续行以空格开头。 */
    private fun fold(line: String): String {
        val bytes = line.toByteArray(Charsets.UTF_8)
        if (bytes.size <= 75) return line
        val out = StringBuilder()
        var start = 0
        var first = true
        while (start < bytes.size) {
            var end = minOf(start + if (first) 75 else 74, bytes.size)
            while (end < bytes.size && (bytes[end].toInt() and 0xC0) == 0x80) end--
            if (end <= start) end = minOf(start + 1, bytes.size)
            if (!first) out.append("\r\n ")
            out.append(String(bytes, start, end - start, Charsets.UTF_8))
            start = end
            first = false
        }
        return out.toString()
    }

    private fun eventStart(event: ClassEventEntity): Instant? {
        val date = runCatching { LocalDate.parse(event.date) }.getOrNull() ?: return null
        val time = runCatching { LocalTime.parse(event.startTime) }.getOrNull() ?: return null
        return LocalDateTime.of(date, time).atZone(CUC_ZONE).toInstant()
    }

    private fun eventEnd(event: ClassEventEntity): Instant? {
        val date = runCatching { LocalDate.parse(event.date) }.getOrNull() ?: return null
        val time = runCatching { LocalTime.parse(event.endTime) }.getOrNull() ?: return null
        return LocalDateTime.of(date, time).atZone(CUC_ZONE).toInstant()
    }

    private fun eventUid(event: ClassEventEntity): String =
        "${event.teachingClassId}-${event.date}-${event.startTime}@cucbell"

    private fun eventSummary(event: ClassEventEntity): String =
        if (event.isAdjusted) "${event.displayName}（调课）" else event.displayName

    private fun eventDescription(event: ClassEventEntity): String {
        val parts = mutableListOf<String>()
        if (event.courseName.isNotBlank() && event.courseName != event.displayName) {
            parts += event.courseName
        }
        parts += "第${event.startPeriod}-${event.endPeriod}节 · 第${event.weekNo}周"
        event.teacher?.takeIf { it.isNotBlank() }?.let { parts += it }
        parts += "由轻传（CUC Lite）导出"
        return parts.joinToString(" · ")
    }

    /** RFC 5545 文本转义。 */
    fun escape(value: String): String =
        value.replace("\\", "\\\\")
            .replace(";", "\\;")
            .replace(",", "\\,")
            .replace("\r\n", "\\n")
            .replace("\n", "\\n")
}