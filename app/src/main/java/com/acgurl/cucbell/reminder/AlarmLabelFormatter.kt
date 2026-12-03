package com.acgurl.cucbell.reminder

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 系统时钟闹钟标签构造器（纯函数，设计 §1.5 / §6.2）。
 * 所有写入系统时钟的闹钟标签必须携带 `[CUC]` 前缀，用于定向清理与台账核对。
 */
object AlarmLabelFormatter {

    const val PREFIX = "[CUC]"
    const val WEEKLY_PREFIX = "[CUC]早八·每周"

    private val MM_DD: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")
    private val WEEKDAY_CN = listOf("一", "二", "三", "四", "五", "六", "日")

    fun formatEarlyEight(date: LocalDate, courseName: String): String {
        val shortName = sanitizeAndTruncate(courseName, 8).ifEmpty { "早课" }
        return "$PREFIX${date.format(MM_DD)}早八 $shortName"
    }

    fun formatWeeklyEarlyEight(weekday: Int): String {
        val cn = WEEKDAY_CN.getOrNull(weekday - 1) ?: weekday.toString()
        return "$WEEKLY_PREFIX$cn"
    }

    fun formatTodoAlarm(dueDate: LocalDate, title: String): String {
        val shortTitle = sanitizeAndTruncate(title, 8).ifEmpty { "截止提醒" }
        return "${PREFIX}待办${dueDate.format(MM_DD)} $shortTitle"
    }

    fun formatExamAlarm(examDate: LocalDate, courseName: String): String {
        val shortName = sanitizeAndTruncate(courseName, 8).ifEmpty { "考试提醒" }
        return "${PREFIX}考试${examDate.format(MM_DD)} $shortName"
    }

    internal fun sanitizeAndTruncate(raw: String, maxChars: Int): String {
        val cleaned = buildString {
            for (ch in raw.trim()) {
                if (!ch.isISOControl() && ch != '\n' && ch != '\r' && ch != '\t') {
                    append(ch)
                } else {
                    append(' ')
                }
            }
        }.replace(Regex("\\s+"), " ").trim()
        if (cleaned.length <= maxChars) return cleaned
        return cleaned.substring(0, maxChars).trimEnd()
    }
}
