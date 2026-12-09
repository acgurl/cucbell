package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.parsing.ExamItem
import com.acgurl.cucbell.util.Dates
import java.time.ZoneId

enum class UpcomingReminderKind { COURSE, TODO, EXAM }

/** 一条已经排上、还没到点的通知类提醒（只用于展示与诊断，不代表又注册了一次任务）。 */
data class UpcomingReminder(
    val key: String,
    val kind: UpcomingReminderKind,
    val atEpoch: Long,
    val title: String,
    val detail: String,
)

/**
 * 「即将提醒」规划器（纯函数）：用与真正排程完全相同的规划器重算未来窗口内的通知类提醒，
 * 让用户在 App 里就能看到「排上了哪些、几点触发」，而不是只能等通知到了才知道。
 *
 * 只读本地数据，不注册任何 WorkManager 任务；各开关与真实调度器保持一致。
 */
object UpcomingReminderPlanner {

    private const val DAY_MILLIS = 24L * 60L * 60L * 1_000L
    private const val MAX_ITEMS = 30

    fun plan(
        nowEpoch: Long,
        events: List<ClassEventEntity>,
        todos: List<TodoEntity>,
        exams: List<ExamItem>,
        courseReminderEnabled: Boolean,
        courseLeadMinutes: Int,
        todoOffsetsHours: List<Int>,
        examRemindersEnabled: Boolean,
        horizonDays: Int = 7,
        courseHorizonDays: Int = CourseReminderScheduler.WINDOW_DAYS,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<UpcomingReminder> {
        val items = mutableListOf<UpcomingReminder>()
        val horizon = nowEpoch + horizonDays * DAY_MILLIS

        // 课前提醒只排未来 courseHorizonDays 天，窗口之外的课要等后续同步才会真正排上，不在这里虚列。
        if (courseReminderEnabled) {
            val eventsById = events.associateBy { it.id }
            val courseHorizon = nowEpoch + courseHorizonDays * DAY_MILLIS
            CourseReminderPlanner.plan(events, nowEpoch, courseLeadMinutes, courseHorizon, zoneId)
                .filter { it.stage == CourseReminderStage.LEAD }
                .forEach { task ->
                    val event = eventsById[task.eventId] ?: return@forEach
                    val detail = buildString {
                        append(event.startTime.take(5)).append(" 上课")
                        event.room?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                    }
                    items += UpcomingReminder(
                        key = task.uniqueName,
                        kind = UpcomingReminderKind.COURSE,
                        atEpoch = task.triggerAtEpoch,
                        title = event.displayName,
                        detail = detail,
                    )
                }
        }

        if (todoOffsetsHours.isNotEmpty()) {
            TodoReminderPlanner.plan(todos, todoOffsetsHours, nowEpoch).forEach { plan ->
                val detail = buildString {
                    if (plan.courseName.isNotBlank()) append(plan.courseName).append(" · ")
                    append(Dates.formatLocalDateTime(plan.endAtEpoch, zoneId)).append(" 截止")
                    append(" · 提前 ").append(plan.offsetHours).append(" 小时")
                }
                items += UpcomingReminder(
                    key = plan.uniqueWorkName,
                    kind = UpcomingReminderKind.TODO,
                    atEpoch = nowEpoch + plan.delayMillis,
                    title = plan.title,
                    detail = detail,
                )
            }
        }

        if (examRemindersEnabled) {
            exams.forEach { exam ->
                CampusReminderPlanner.examMoments(exam, nowEpoch).forEach { moment ->
                    if (moment.atEpochMillis > horizon) return@forEach
                    items += UpcomingReminder(
                        key = moment.key,
                        kind = UpcomingReminderKind.EXAM,
                        atEpoch = moment.atEpochMillis,
                        title = moment.title,
                        detail = moment.body,
                    )
                }
            }
        }

        return items
            .filter { it.atEpoch > nowEpoch && it.atEpoch <= horizon }
            .sortedBy { it.atEpoch }
            .distinctBy { it.key }
            .take(MAX_ITEMS)
    }
}
