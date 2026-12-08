package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.ClassEventEntity
import java.time.ZoneId

/**
 * 单个课程提醒任务。`uniqueName` 只包含事件与阶段，重排时用 REPLACE 覆盖旧触发时间。
 */
data class CourseReminderTask(
    val eventId: Long,
    val stage: CourseReminderStage,
    val triggerAtEpoch: Long,
) {
    val uniqueName: String = "course_live_${eventId}_${stage.wireValue}"
}

/**
 * 把课表事件展开成 WorkManager 单次任务（纯函数，便于用固定时钟单测）。
 *
 * 规则：
 * - 只排未来窗口内、尚未结束的课程；
 * - 课前任务在 `上课时间 - 提前量` 触发，若该时刻已过则立即触发（用于同步/启动补偿）；
 * - 已经开始但未结束的课程只补一个「上课中」任务；
 * - 每节课都排下课取消任务，避免通知滞留。
 */
object CourseReminderPlanner {

    fun plan(
        events: List<ClassEventEntity>,
        nowEpoch: Long,
        leadMinutes: Int,
        windowEndEpoch: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<CourseReminderTask> {
        val leadMillis = leadMinutes.coerceAtLeast(0) * 60_000L
        val tasks = mutableListOf<CourseReminderTask>()

        for (event in events) {
            val startAt = CourseLiveNotificationFormatter.startEpoch(event, zoneId) ?: continue
            val endAt = CourseLiveNotificationFormatter.endEpoch(event, zoneId) ?: continue
            if (endAt <= startAt || endAt <= nowEpoch) continue
            if (startAt > windowEndEpoch) continue

            if (nowEpoch < startAt) {
                val leadAt = (startAt - leadMillis).coerceAtLeast(nowEpoch)
                if (leadAt <= windowEndEpoch) {
                    tasks += CourseReminderTask(event.id, CourseReminderStage.LEAD, leadAt)
                }
                tasks += CourseReminderTask(event.id, CourseReminderStage.START, startAt)
            } else {
                // 同步或启动发生在课堂中途：立即补一张「正在上课」实况卡。
                tasks += CourseReminderTask(event.id, CourseReminderStage.START, nowEpoch)
            }

            if (endAt <= windowEndEpoch) {
                tasks += CourseReminderTask(event.id, CourseReminderStage.END, endAt)
            }
        }

        return tasks
            .distinctBy { it.eventId to it.stage }
            .sortedWith(compareBy({ it.triggerAtEpoch }, { it.stage.ordinal }))
    }
}