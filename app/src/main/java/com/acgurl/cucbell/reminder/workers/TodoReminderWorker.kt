package com.acgurl.cucbell.reminder.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.reminder.ReminderDeliveryLog
import com.acgurl.cucbell.reminder.TodoLiveNotificationManager
import com.acgurl.cucbell.reminder.recordDelivery

/**
 * 待办提醒 WorkManager Worker（设计 §6.6）：
 * 到点回查 Room 数据库确认该待办仍存在且未过期后再投递实况提醒（Android 16+ 灵动岛/实况小窗或高优先级通知）。
 */
class TodoReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        AppGraph.initialize(applicationContext)
        val settings = AppGraph.settingsRepository.current()
        if (!settings.notificationsEnabled) return Result.success()

        val todoId = inputData.getLong(KEY_TODO_ID, -1L)
        val offsetHours = inputData.getInt(KEY_OFFSET_HOURS, 1)
        if (todoId <= 0L) return Result.success()

        val todo = AppGraph.database.todoDao().getById(todoId) ?: return Result.success()
        val now = System.currentTimeMillis()
        val endEpoch = todo.endAtEpoch ?: return Result.success()
        if (endEpoch <= now) return Result.success()

        AppGraph.reminderPersistence.recordDelivery(
            ReminderDeliveryLog.KIND_TODO,
            inputData.getLong(ReminderDeliveryLog.PLANNED_AT_KEY, 0L),
        )
        TodoLiveNotificationManager.postTodoReminder(
            context = applicationContext,
            todo = todo,
            offsetHours = offsetHours,
            liveUpdatesEnabled = settings.todoLiveUpdatesEnabled,
            nowEpoch = now,
        )
        return Result.success()
    }

    companion object {
        const val KEY_TODO_ID = "todo_id"
        const val KEY_OFFSET_HOURS = "offset_hours"
    }
}
