package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.parsing.ExamItem
import com.acgurl.cucbell.util.Dates
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 待办「灵动岛 / 实况小窗」通知的纯 Kotlin 规格模型（无 Android 框架依赖，便于 JVM 单测）。
 */
data class TodoLiveNotificationSpec(
    val notificationId: Int,
    val todoId: Long,
    val title: String,
    val contentText: String,
    val expandedText: String,
    val courseName: String?,
    val endAtEpoch: Long,
    val remainingMillis: Long,
    val timeoutAfterMillis: Long,
    val progress: Int,
    val shortCriticalText: String?,
    val isUrgent: Boolean,
)

/**
 * 待办实况通知文案、进度段与状态栏胶囊短文本规划器。
 *
 * Android 16 实况胶囊（status bar chip）宽度上限为 96dp，且仅当文本长度 < 7 字符时保证完整展示；
 * 当距离截止 <= 2 小时时令 [shortCriticalText] 为 null，由系统的 `setWhen` + 倒计时器直接驱动实时倒计时胶囊。
 */
object TodoLiveNotificationFormatter {

    const val PREVIEW_NOTIFICATION_ID = 49_999
    const val LIVE_NOTIFICATION_ID_BASE = 50_000
    const val LIVE_NOTIFICATION_ID_SPAN = 100_000

    const val PROGRESS_MAX = 100
    const val SEGMENT_CALM_LENGTH = 50
    const val SEGMENT_SOON_LENGTH = 35
    const val SEGMENT_URGENT_LENGTH = 15
    const val POINT_SOON = 50
    const val POINT_URGENT = 85

    private const val HOUR_MS = 3_600_000L
    private const val TWO_HOURS_MS = 2L * HOUR_MS
    private const val TWELVE_HOURS_MS = 12L * HOUR_MS
    private const val FORTY_EIGHT_HOURS_MS = 48L * HOUR_MS
    private const val MIN_TIMEOUT_MS = 60_000L

    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val MONTH_DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd")

    fun notificationIdForTodo(todoId: Long): Int =
        LIVE_NOTIFICATION_ID_BASE + Math.floorMod(todoId, LIVE_NOTIFICATION_ID_SPAN.toLong()).toInt()

    /**
     * 将剩余截止时间映射为 0..100 的分段紧迫度进度：
     * - `[0..50)`：48h -> 12h 提前准备段
     * - `[50..85)`：12h -> 1h 临近加速段
     * - `[85..100]`：1h -> 0 最后冲刺段
     */
    fun computeUrgencyProgress(remainingMillis: Long): Int {
        if (remainingMillis <= 0L) return PROGRESS_MAX
        if (remainingMillis >= FORTY_EIGHT_HOURS_MS) return 5
        return when {
            remainingMillis > TWELVE_HOURS_MS -> {
                val elapsed = FORTY_EIGHT_HOURS_MS - remainingMillis
                5 + ((elapsed * 45L) / (FORTY_EIGHT_HOURS_MS - TWELVE_HOURS_MS)).toInt()
            }
            remainingMillis > HOUR_MS -> {
                val elapsed = TWELVE_HOURS_MS - remainingMillis
                50 + ((elapsed * 35L) / (TWELVE_HOURS_MS - HOUR_MS)).toInt()
            }
            else -> {
                val elapsed = HOUR_MS - remainingMillis
                (85 + ((elapsed * 14L) / HOUR_MS).toInt()).coerceIn(85, 99)
            }
        }
    }

    /**
     * 生成状态栏胶囊短文本（严格 < 7 字符），剩余 <= 2 小时返回 null 以启用系统原生实时倒计时胶囊。
     */
    fun formatShortCriticalText(
        endAtEpoch: Long,
        nowEpoch: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String? {
        val remainingMillis = endAtEpoch - nowEpoch
        if (remainingMillis <= TWO_HOURS_MS) return null
        val today = Instant.ofEpochMilli(nowEpoch).atZone(zoneId).toLocalDate()
        val dueDateTime = Instant.ofEpochMilli(endAtEpoch).atZone(zoneId).toLocalDateTime()
        val dueDate = dueDateTime.toLocalDate()
        return when (dueDate) {
            today -> "今${dueDateTime.format(TIME_FMT)}"
            today.plusDays(1) -> "明${dueDateTime.format(TIME_FMT)}"
            else -> dueDateTime.format(MONTH_DAY_FMT)
        }
    }

    fun buildSpec(
        todo: TodoEntity,
        offsetHours: Int?,
        nowEpoch: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): TodoLiveNotificationSpec? {
        val endAtEpoch = todo.endAtEpoch ?: return null
        val remainingMillis = endAtEpoch - nowEpoch
        if (remainingMillis <= 0L) return null

        val courseName = todo.courseName?.trim()?.takeIf { it.isNotEmpty() }
        val dueText = Dates.formatLocalDateTime(endAtEpoch, zoneId)
        val relText = Dates.formatRelativeRemaining(endAtEpoch, nowEpoch)
        val isUrgent = remainingMillis <= HOUR_MS

        val title = when {
            isUrgent -> "待办即将截止 · $relText"
            offsetHours != null && offsetHours > 0 -> "待办还有 ${offsetHours} 小时截止"
            else -> "待办截止倒计时 · $relText"
        }
        val contentText = buildString {
            if (courseName != null) {
                append('[').append(courseName).append("] ")
            }
            append(todo.title)
        }
        val expandedText = "$contentText（截止 $dueText）"

        return TodoLiveNotificationSpec(
            notificationId = notificationIdForTodo(todo.id),
            todoId = todo.id,
            title = title,
            contentText = contentText,
            expandedText = expandedText,
            courseName = courseName,
            endAtEpoch = endAtEpoch,
            remainingMillis = remainingMillis,
            timeoutAfterMillis = remainingMillis.coerceAtLeast(MIN_TIMEOUT_MS),
            progress = computeUrgencyProgress(remainingMillis),
            shortCriticalText = formatShortCriticalText(endAtEpoch, nowEpoch, zoneId),
            isUrgent = isUrgent,
        )
    }
}

data class ExamLiveNotificationSpec(
    val notificationId: Int,
    val examId: String,
    val title: String,
    val contentText: String,
    val expandedText: String,
    val subText: String?,
    val startAtEpoch: Long,
    val remainingMillis: Long,
    val timeoutAfterMillis: Long,
    val progress: Int,
    val shortCriticalText: String?,
    val isUrgent: Boolean,
)

object ExamLiveNotificationFormatter {

    const val EXAM_LIVE_NOTIFICATION_ID_BASE = 160_000
    const val EXAM_LIVE_NOTIFICATION_ID_SPAN = 100_000
    private const val HOUR_MS = 3_600_000L
    private const val MIN_TIMEOUT_MS = 60_000L

    fun notificationIdForExam(examId: String): Int =
        EXAM_LIVE_NOTIFICATION_ID_BASE + Math.floorMod(examId.hashCode(), EXAM_LIVE_NOTIFICATION_ID_SPAN)

    fun buildSpec(
        exam: ExamItem,
        nowEpoch: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ExamLiveNotificationSpec? {
        val startAtEpoch = exam.startAtEpoch ?: return null
        val remainingMillis = startAtEpoch - nowEpoch
        if (remainingMillis <= 0L) return null

        val relText = Dates.formatRelativeRemaining(startAtEpoch, nowEpoch)
        val isUrgent = remainingMillis <= HOUR_MS
        val title = if (isUrgent) {
            "考试即将开始 · $relText"
        } else {
            "考试倒计时 · $relText"
        }

        val roomPart = exam.room?.trim()?.takeIf { it.isNotEmpty() }
        val seatPart = exam.seatNumber?.trim()?.takeIf { it.isNotEmpty() }?.let { "座位 $it" }
        val locationSummary = listOfNotNull(roomPart, seatPart).joinToString(" · ")
        val contentText = buildString {
            append(exam.courseName)
            if (locationSummary.isNotEmpty()) {
                append(" · ").append(locationSummary)
            }
        }
        val timeText = Dates.formatLocalDateTime(startAtEpoch, zoneId)
        val expandedText = if (locationSummary.isNotEmpty()) {
            "${exam.courseName}（$timeText @ $locationSummary）"
        } else {
            "${exam.courseName}（$timeText）"
        }

        return ExamLiveNotificationSpec(
            notificationId = notificationIdForExam(exam.id),
            examId = exam.id,
            title = title,
            contentText = contentText,
            expandedText = expandedText,
            subText = locationSummary.takeIf { it.isNotEmpty() } ?: exam.examName,
            startAtEpoch = startAtEpoch,
            remainingMillis = remainingMillis,
            timeoutAfterMillis = remainingMillis.coerceAtLeast(MIN_TIMEOUT_MS),
            progress = TodoLiveNotificationFormatter.computeUrgencyProgress(remainingMillis),
            shortCriticalText = TodoLiveNotificationFormatter.formatShortCriticalText(startAtEpoch, nowEpoch, zoneId),
            isUrgent = isUrgent,
        )
    }
}
