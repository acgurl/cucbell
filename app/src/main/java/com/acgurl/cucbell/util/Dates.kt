package com.acgurl.cucbell.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 本地日期与时间工具（设计 §5.1 / §5.2 / §10 R5）。
 * 对齐引擎 util.js todayLocal/addDays/weekdayOf 语义：本地时区、YYYY-MM-DD。
 */
object Dates {

    private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val DATE_TIME_DISPLAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
    private val FULL_DATE_TIME_DISPLAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val CUC_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    fun today(zoneId: ZoneId = ZoneId.systemDefault()): String =
        LocalDate.now(zoneId).format(DATE_FORMAT)

    fun format(date: LocalDate): String = date.format(DATE_FORMAT)

    fun formatTime(time: LocalTime): String = time.format(TIME_FORMAT)

    fun parse(value: String?): LocalDate? {
        if (value.isNullOrBlank()) return null
        return runCatching { LocalDate.parse(value.trim().take(10), DATE_FORMAT) }.getOrNull()
    }

    /** 解析 "HH:mm" 或 "HH:mm:ss" 为 LocalTime。 */
    fun parseLocalTime(value: String?): LocalTime? {
        if (value.isNullOrBlank()) return null
        val trimmed = value.trim()
        val hhmm = if (trimmed.length >= 5) trimmed.substring(0, 5) else trimmed
        return runCatching { LocalTime.parse(hhmm, TIME_FORMAT) }.getOrNull()
    }

    /** 周几（1~7，周一=1，周日=7，对齐上游 XQJ 约定）。 */
    fun weekdayOf(date: LocalDate): Int = date.dayOfWeek.value

    fun addDays(value: String, days: Int): String? =
        parse(value)?.plusDays(days.toLong())?.format(DATE_FORMAT)

    /**
     * 学期第几周（修复：days < 0 时直接返回 0，避免整型除法向零截断把开学前 6 天误算为第 1 周）。
     */
    fun weekNumberOf(date: LocalDate, termStart: LocalDate): Int {
        val days = ChronoUnit.DAYS.between(termStart, date)
        if (days < 0L) return 0
        return (days / 7L).toInt() + 1
    }

    /** 根据学期起始日 + 教学周(1-based) + 星期几(1..7) 换算具体日期（设计 §5.1）。 */
    fun dateOf(termStart: LocalDate, weekNo: Int, weekday: Int): LocalDate? {
        if (weekNo < 1 || weekday !in 1..7) return null
        val offsetDays = (weekNo - 1).toLong() * 7L + (weekday - 1).toLong()
        return termStart.plusDays(offsetDays)
    }

    /**
     * 解析畅课待办 end_time（设计 §5.2 & §10 R5）：
     * 首选标准 ISO-8601 UTC（如 2026-12-06T14:00:00Z）及带时区偏移格式，
     * 异常无时区格式按 Asia/Shanghai 兜底，全部失败返回 null（单条跳过，不阻塞）。
     */
    fun parseUtcInstant(raw: String?): Instant? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        runCatching { return Instant.parse(trimmed) }
        runCatching { return OffsetDateTime.parse(trimmed).toInstant() }
        runCatching { return ZonedDateTime.parse(trimmed).toInstant() }
        val localPatterns = listOf(
            DateTimeFormatter.ISO_LOCAL_DATE_TIME,
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        )
        for (formatter in localPatterns) {
            runCatching {
                return LocalDateTime.parse(trimmed, formatter).atZone(CUC_ZONE).toInstant()
            }
        }
        return null
    }

    fun formatLocalDateTime(epochMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zoneId).toLocalDateTime().format(DATE_TIME_DISPLAY_FORMAT)

    fun formatFullLocalDateTime(epochMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zoneId).toLocalDateTime().format(FULL_DATE_TIME_DISPLAY_FORMAT)

    fun formatRelativeRemaining(
        endAtEpoch: Long?,
        nowEpoch: Long = System.currentTimeMillis(),
    ): String {
        if (endAtEpoch == null) return "无截止时间"
        val diffMillis = endAtEpoch - nowEpoch
        if (diffMillis <= 0L) {
            val overdueHours = (-diffMillis) / 3_600_000L
            return when {
                overdueHours < 1L -> "已过期"
                overdueHours < 24L -> "已过期 ${overdueHours}小时"
                else -> "已过期 ${overdueHours / 24}天"
            }
        }
        val totalMinutes = diffMillis / 60_000L
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        val days = hours / 24L
        return when {
            days >= 1L -> "还剩 ${days}天${hours % 24}小时"
            hours >= 1L -> "还剩 ${hours}小时${minutes}分"
            else -> "还剩 ${maxOf(1L, minutes)}分钟"
        }
    }
}
