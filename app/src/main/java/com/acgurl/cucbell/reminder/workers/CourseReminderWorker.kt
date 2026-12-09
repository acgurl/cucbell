package com.acgurl.cucbell.reminder.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.reminder.CourseLiveNotificationFormatter
import com.acgurl.cucbell.reminder.CourseLiveNotificationManager
import com.acgurl.cucbell.reminder.CourseReminderStage
import com.acgurl.cucbell.reminder.ReminderDeliveryLog
import com.acgurl.cucbell.reminder.recordDelivery
import com.acgurl.cucbell.widget.CucBellWidgetProvider

/**
 * 课程实况提醒 WorkManager Worker。
 *
 * 触发时间由 [com.acgurl.cucbell.reminder.CourseReminderScheduler] 排好；
 * 到点后回查 Room 中的课表事件，确认课程仍存在且未结束后再投递，避免课表变更后发出过期提醒。
 */
class CourseReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        AppGraph.initialize(applicationContext)
        val eventId = inputData.getLong(KEY_EVENT_ID, -1L)
        val stage = CourseReminderStage.fromWire(inputData.getString(KEY_STAGE))
        if (eventId <= 0L || stage == null) return Result.success()

        val settings = AppGraph.settingsRepository.current()
        val enabled = settings.notificationsEnabled && settings.courseReminderEnabled
        if (!enabled) {
            CourseLiveNotificationManager.cancel(applicationContext, eventId)
            return Result.success()
        }

        val event = AppGraph.database.classEventDao().getById(eventId)
        if (event == null) {
            CourseLiveNotificationManager.cancel(applicationContext, eventId)
            return Result.success()
        }

        val now = System.currentTimeMillis()
        val startAt = CourseLiveNotificationFormatter.startEpoch(event)
        val endAt = CourseLiveNotificationFormatter.endEpoch(event)
        if (startAt == null || endAt == null || endAt <= now) {
            CourseLiveNotificationManager.cancel(applicationContext, eventId)
            CucBellWidgetProvider.refreshAll(applicationContext)
            return Result.success()
        }

        // 记下计划时刻与实际到点时刻的差，供「提醒与自检」统计延迟
        AppGraph.reminderPersistence.recordDelivery(
            ReminderDeliveryLog.KIND_COURSE,
            inputData.getLong(ReminderDeliveryLog.PLANNED_AT_KEY, 0L),
        )

        when (stage) {
            CourseReminderStage.LEAD -> {
                if (now >= startAt) {
                    CourseLiveNotificationManager.postOngoing(applicationContext, event, now)
                } else {
                    CourseLiveNotificationManager.postLead(
                        context = applicationContext,
                        event = event,
                        leadMinutes = settings.courseReminderLeadMinutes,
                        nowEpoch = now,
                    )
                }
            }
            CourseReminderStage.START -> {
                CourseLiveNotificationManager.postOngoing(applicationContext, event, now)
            }
            CourseReminderStage.END -> {
                CourseLiveNotificationManager.cancel(applicationContext, eventId)
            }
        }
        // 上课 / 下课正是小组件在「正在上课」与「下一节」之间切换的时刻，顺带刷新，
        // 不用等系统 30 分钟一次的定时更新
        if (stage != CourseReminderStage.LEAD) {
            CucBellWidgetProvider.refreshAll(applicationContext)
        }
        return Result.success()
    }

    companion object {
        const val KEY_EVENT_ID = "course_event_id"
        const val KEY_STAGE = "course_stage"
    }
}