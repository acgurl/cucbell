package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.parsing.ExamItem
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 提醒时点计算纯函数：与通知、WorkManager 解耦，方便 JVM 单测。
 */
object CampusReminderPlanner {

    private val CUC_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
    private val DUE_TIME: LocalTime = LocalTime.of(9, 0)
    private val EXAM_EVE_TIME: LocalTime = LocalTime.of(20, 0)

    data class ReminderMoment(
        val key: String,
        val atEpochMillis: Long,
        val title: String,
        val body: String,
    )

    const val DEFAULT_QUIET_START_HOUR = 22
    const val DEFAULT_QUIET_END_HOUR = 8

    /** 夜间免打扰：默认 22:00–08:00（Asia/Shanghai）。 */
    fun isQuietHour(nowEpochMillis: Long, zone: ZoneId = CUC_ZONE): Boolean =
        isQuietHour(nowEpochMillis, DEFAULT_QUIET_START_HOUR, DEFAULT_QUIET_END_HOUR, zone)

    /** 自定义免打扰时段（整点），与设置页的「夜间免打扰」起止时间一致。 */
    fun isQuietHour(
        nowEpochMillis: Long,
        startHour: Int,
        endHour: Int,
        zone: ZoneId = CUC_ZONE,
    ): Boolean = isQuietHourOfDay(Instant.ofEpochMilli(nowEpochMillis).atZone(zone).hour, startHour, endHour)

    /**
     * 整点判定的纯逻辑：起止相同视为空时段；起点大于终点表示跨零点（如 22 → 8）；
     * 含起点、不含终点。
     */
    internal fun isQuietHourOfDay(hour: Int, startHour: Int, endHour: Int): Boolean {
        if (startHour == endHour) return false
        return if (startHour > endHour) {
            hour >= startHour || hour < endHour
        } else {
            hour >= startHour && hour < endHour
        }
    }

    /** 支持 `2026-12-15`、`2026/12/15`、`2026-12-15 10:20:30` 等汇文日期格式。 */
    fun parseDueDate(raw: String?): LocalDate? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val normalized = text.replace('/', '-').replace('.', '-').take(10)
        return runCatching { LocalDate.parse(normalized) }.getOrNull()
    }

    /**
     * 借阅到期提醒：到期前 3 天、前 1 天、当天 09:00。
     * 已经过去超过 7 天的旧借阅不再补发。
     */
    fun borrowMoments(
        itemKey: String,
        title: String,
        dueDate: LocalDate,
        nowEpochMillis: Long,
        zone: ZoneId = CUC_ZONE,
    ): List<ReminderMoment> {
        val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zone).toLocalDate()
        if (dueDate.isBefore(today.minusDays(7))) return emptyList()
        return listOf(3 to "还有 3 天到期", 1 to "明天到期", 0 to "今天到期")
            .mapNotNull { (daysBefore, label) ->
                val date = dueDate.minusDays(daysBefore.toLong())
                if (date.isBefore(today)) return@mapNotNull null
                val at = LocalDateTime.of(date, DUE_TIME).atZone(zone).toInstant().toEpochMilli()
                // 当天 09:00 已过时，改为立即提醒一次；更早的日期不再补发。
                val effectiveAt = if (at <= nowEpochMillis) {
                    if (date == today) nowEpochMillis + 60_000L else return@mapNotNull null
                } else {
                    at
                }
                ReminderMoment(
                    key = "borrow:$itemKey:$dueDate:D-$daysBefore",
                    atEpochMillis = effectiveAt,
                    title = "图书$label",
                    body = "《$title》$label（应还 $dueDate）",
                )
            }
    }

    /**
     * 考试提醒：前一天 20:00 与开考前 1 小时。
     * 没有明确开考时间的考试不生成提醒，避免编造时间。
     */
    fun examMoments(
        exam: ExamItem,
        nowEpochMillis: Long,
        zone: ZoneId = CUC_ZONE,
    ): List<ReminderMoment> {
        val startAt = exam.startAtEpoch ?: return emptyList()
        if (startAt <= nowEpochMillis) return emptyList()
        val start = Instant.ofEpochMilli(startAt).atZone(zone)
        val title = exam.courseName.ifBlank { exam.examName ?: "考试" }
        val timeText = start.toLocalTime().toString().take(5)
        val roomText = exam.room?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
        val eve = LocalDateTime.of(start.toLocalDate().minusDays(1), EXAM_EVE_TIME)
            .atZone(zone).toInstant().toEpochMilli()
        val hourBefore = startAt - 60L * 60_000L
        return listOf(
            ReminderMoment(
                key = "exam:${exam.id}:eve:${start.toLocalDate()}",
                atEpochMillis = eve,
                title = "明天有考试：$title",
                body = "$timeText$roomText，提前准备好证件与文具",
            ),
            ReminderMoment(
                key = "exam:${exam.id}:hour:$startAt",
                atEpochMillis = hourBefore,
                title = if (hourBefore <= nowEpochMillis) "考试即将开始" else "考试 1 小时后开始",
                body = "$title · $timeText$roomText",
            ),
        ).mapNotNull { moment ->
            when {
                moment.atEpochMillis > nowEpochMillis -> moment
                // 开考前一小时提醒点已过但考试还没开始：立即补发一次。
                moment.key.contains(":hour:") -> moment.copy(atEpochMillis = nowEpochMillis + 60_000L)
                else -> null
            }
        }
    }

    /**
     * 课表指纹：课程、日期、节次、地点、调课标记任一变化都会改变指纹。
     * 用 SHA-256 而不是 String.hashCode，避免短指纹碰撞造成漏报。
     */
    fun timetableFingerprint(events: List<ClassEventEntity>): String {
        if (events.isEmpty()) return "empty"
        val payload = events
            .sortedWith(
                compareBy<ClassEventEntity>(
                    { it.teachingClassId },
                    { it.date },
                    { it.startTime },
                    { it.endTime },
                    { it.weekNo },
                ),
            )
            .joinToString("\n") {
                "${it.teachingClassId}|${it.date}|${it.startTime}|${it.endTime}|" +
                    "${it.weekNo}|${it.room.orEmpty()}|${it.isAdjusted}"
            }
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}