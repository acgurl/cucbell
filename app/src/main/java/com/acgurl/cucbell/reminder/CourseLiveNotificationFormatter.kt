package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.util.Dates
import java.time.ZoneId
import java.time.ZonedDateTime

/** 课程实况提醒的两个投递阶段；下课阶段只做取消，不生成通知规格。 */
enum class CourseReminderStage(val wireValue: String) {
    LEAD("lead"),
    START("start"),
    END("end"),
    ;

    companion object {
        fun fromWire(value: String?): CourseReminderStage? =
            entries.firstOrNull { it.wireValue == value }
    }
}

/**
 * 课程「灵动岛 / 实况小窗」通知规格（纯 Kotlin，无 Android 框架依赖，便于 JVM 单测）。
 *
 * [countdownToEpoch] 由系统 `setWhen` + `setChronometerCountDown` 驱动：
 * - 课前阶段倒计时到上课；
 * - 上课中阶段倒计时到下课。
 */
data class CourseLiveNotificationSpec(
    val notificationId: Int,
    val eventId: Long,
    val stage: CourseReminderStage,
    val title: String,
    val contentText: String,
    val expandedText: String,
    val subText: String?,
    val startAtEpoch: Long,
    val endAtEpoch: Long,
    val countdownToEpoch: Long,
    val progress: Int,
    val timeoutAfterMillis: Long,
    val isUrgent: Boolean,
)

/**
 * 课程实况通知的文案、进度与通知 ID 规划器。
 *
 * 与待办实况保持一致的红线：不使用 RemoteViews / setColorized / setGroupSummary，
 * 以免系统取消 Promoted Ongoing 晋升资格。
 */
object CourseLiveNotificationFormatter {

    const val LIVE_NOTIFICATION_ID_BASE = 260_000
    const val LIVE_NOTIFICATION_ID_SPAN = 100_000
    const val PROGRESS_MAX = 100

    private const val MINUTE_MS = 60_000L
    private const val END_GRACE_MS = 5L * MINUTE_MS
    private const val URGENT_MS = 5L * MINUTE_MS

    fun notificationIdForEvent(eventId: Long): Int =
        LIVE_NOTIFICATION_ID_BASE +
            Math.floorMod(eventId, LIVE_NOTIFICATION_ID_SPAN.toLong()).toInt()

    fun startEpoch(event: ClassEventEntity, zoneId: ZoneId = ZoneId.systemDefault()): Long? =
        epochOf(event.date, event.startTime, zoneId)

    fun endEpoch(event: ClassEventEntity, zoneId: ZoneId = ZoneId.systemDefault()): Long? =
        epochOf(event.date, event.endTime, zoneId)

    /**
     * 课前规格：倒计时到上课。已经开始或已结束的课程返回 null。
     */
    fun buildLeadSpec(
        event: ClassEventEntity,
        leadMinutes: Int,
        nowEpoch: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): CourseLiveNotificationSpec? {
        val startAt = startEpoch(event, zoneId) ?: return null
        val endAt = endEpoch(event, zoneId) ?: return null
        if (endAt <= startAt || nowEpoch >= startAt || nowEpoch >= endAt) return null

        val courseName = event.courseName.trim().ifEmpty { event.displayName.trim() }
        if (courseName.isEmpty()) return null

        val remainingMillis = startAt - nowEpoch
        val remainingMinutes = (remainingMillis / MINUTE_MS).toInt().coerceAtLeast(1)
        val startText = event.startTime.take(5)
        val endText = event.endTime.take(5)
        val room = event.room?.trim()?.takeIf { it.isNotEmpty() }

        val contentText = buildString {
            append("还有 ").append(remainingMinutes).append(" 分钟")
            if (room != null) append(" · ").append(room)
        }

        return CourseLiveNotificationSpec(
            notificationId = notificationIdForEvent(event.id),
            eventId = event.id,
            stage = CourseReminderStage.LEAD,
            title = "$courseName · $startText 上课",
            contentText = contentText,
            expandedText = buildString {
                append(courseName).append("（").append(startText).append("–").append(endText)
                if (room != null) append(" @ ").append(room)
                append("）")
            },
            subText = room ?: event.teacher?.trim()?.takeIf { it.isNotEmpty() },
            startAtEpoch = startAt,
            endAtEpoch = endAt,
            countdownToEpoch = startAt,
            progress = progressTowardStart(nowEpoch, startAt, leadMinutes),
            timeoutAfterMillis = (endAt - nowEpoch).coerceAtLeast(MINUTE_MS) + END_GRACE_MS,
            isUrgent = remainingMillis <= URGENT_MS,
        )
    }

    /**
     * 上课中规格：倒计时到下课。已结束或尚未开始的课程返回 null。
     */
    fun buildOngoingSpec(
        event: ClassEventEntity,
        nowEpoch: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): CourseLiveNotificationSpec? {
        val startAt = startEpoch(event, zoneId) ?: return null
        val endAt = endEpoch(event, zoneId) ?: return null
        if (endAt <= startAt || nowEpoch < startAt || nowEpoch >= endAt) return null

        val courseName = event.courseName.trim().ifEmpty { event.displayName.trim() }
        if (courseName.isEmpty()) return null

        val startText = event.startTime.take(5)
        val endText = event.endTime.take(5)
        val room = event.room?.trim()?.takeIf { it.isNotEmpty() }
        val teacher = event.teacher?.trim()?.takeIf { it.isNotEmpty() }

        val contentText = buildString {
            append(startText).append("–").append(endText)
            if (room != null) append(" · ").append(room)
            else if (teacher != null) append(" · ").append(teacher)
        }

        return CourseLiveNotificationSpec(
            notificationId = notificationIdForEvent(event.id),
            eventId = event.id,
            stage = CourseReminderStage.START,
            title = "$courseName · 正在上课",
            contentText = contentText,
            expandedText = buildString {
                append(courseName).append("（").append(startText).append("–").append(endText)
                if (room != null) append(" @ ").append(room)
                if (teacher != null) append(" · ").append(teacher)
                append("）")
            },
            subText = room ?: teacher,
            startAtEpoch = startAt,
            endAtEpoch = endAt,
            countdownToEpoch = endAt,
            progress = progressThroughClass(nowEpoch, startAt, endAt),
            timeoutAfterMillis = (endAt - nowEpoch).coerceAtLeast(MINUTE_MS) + END_GRACE_MS,
            isUrgent = false,
        )
    }

    /** 课前倒计时进度：进入提前量窗口时为 0，到上课时为 100。 */
    fun progressTowardStart(nowEpoch: Long, startAtEpoch: Long, leadMinutes: Int): Int {
        val leadMillis = leadMinutes.coerceAtLeast(0) * MINUTE_MS
        if (leadMillis <= 0L) return PROGRESS_MAX
        val remaining = (startAtEpoch - nowEpoch).coerceAtLeast(0L)
        val elapsed = leadMillis - remaining
        if (elapsed <= 0L) return 0
        return ((elapsed * PROGRESS_MAX) / leadMillis).toInt().coerceIn(0, PROGRESS_MAX)
    }

    /** 上课中进度：上课 0，下课 100。 */
    fun progressThroughClass(nowEpoch: Long, startAtEpoch: Long, endAtEpoch: Long): Int {
        val duration = endAtEpoch - startAtEpoch
        if (duration <= 0L) return PROGRESS_MAX
        val elapsed = (nowEpoch - startAtEpoch).coerceAtLeast(0L)
        return ((elapsed * PROGRESS_MAX) / duration).toInt().coerceIn(0, PROGRESS_MAX)
    }

    private fun epochOf(date: String, time: String, zoneId: ZoneId): Long? {
        val day = Dates.parse(date) ?: return null
        val clock = Dates.parseLocalTime(time) ?: return null
        return ZonedDateTime.of(day, clock, zoneId).toInstant().toEpochMilli()
    }
}