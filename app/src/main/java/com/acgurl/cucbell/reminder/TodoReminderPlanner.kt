package com.acgurl.cucbell.reminder

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.acgurl.cucbell.data.db.TodoDao
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.data.settings.SettingsRepository
import com.acgurl.cucbell.reminder.workers.TodoReminderWorker
import com.acgurl.cucbell.util.AppLog
import java.util.concurrent.TimeUnit

data class TodoReminderPlan(
    val todoId: Long,
    val offsetHours: Int,
    val delayMillis: Long,
    val title: String,
    val courseName: String,
    val endAtEpoch: Long,
) {
    val uniqueWorkName: String get() = "todo_reminder_${todoId}_${offsetHours}h"
}

/**
 * 待办分级提醒规划器（纯函数、可 JVM 单测，设计 §6.6 / §11.1）。
 */
object TodoReminderPlanner {

    const val WORK_TAG = "todo_reminder"

    fun plan(
        todos: List<TodoEntity>,
        offsetsHours: List<Int>,
        nowEpoch: Long = System.currentTimeMillis(),
    ): List<TodoReminderPlan> {
        if (offsetsHours.isEmpty() || todos.isEmpty()) return emptyList()
        val validOffsets = offsetsHours.filter { it > 0 }.distinct().sortedDescending()
        val plans = mutableListOf<TodoReminderPlan>()
        for (todo in todos) {
            val endEpoch = todo.endAtEpoch ?: continue
            if (endEpoch <= nowEpoch) continue
            for (offsetHours in validOffsets) {
                val triggerEpoch = endEpoch - offsetHours.toLong() * 3_600_000L
                val delayMillis = triggerEpoch - nowEpoch
                if (delayMillis <= 0L) continue // 已过档位跳过（设计 §6.6）
                plans.add(
                    TodoReminderPlan(
                        todoId = todo.id,
                        offsetHours = offsetHours,
                        delayMillis = delayMillis,
                        title = todo.title,
                        courseName = todo.courseName.orEmpty(),
                        endAtEpoch = endEpoch,
                    ),
                )
            }
        }
        return plans.sortedBy { it.delayMillis }
    }
}

/**
 * WorkManager 待办提醒调度器（设计 §6.6）：每次重排前先清理旧 tag 再注册新任务，天然去重。
 */
class TodoReminderScheduler(
    context: Context,
    private val todoDao: TodoDao,
    private val settingsRepository: SettingsRepository,
) {

    private val appContext = context.applicationContext
    private val workManager = WorkManager.getInstance(appContext)

    suspend fun rescheduleAll(nowEpoch: Long = System.currentTimeMillis()): Int {
        workManager.cancelAllWorkByTag(TodoReminderPlanner.WORK_TAG)
        val settings = settingsRepository.current()
        if (!settings.notificationsEnabled) {
            TodoLiveNotificationManager.cancelAll(appContext)
            AppLog.i("TodoReminder", "通知总开关已关闭，已清空全部待办提醒任务")
            return 0
        }
        val todos = todoDao.getAll()
        TodoLiveNotificationManager.pruneStale(appContext, todos.map { it.id }.toSet(), nowEpoch)
        val plans = TodoReminderPlanner.plan(todos, settings.todoReminderOffsets, nowEpoch)
        for (plan in plans) {
            val input = Data.Builder()
                .putLong(TodoReminderWorker.KEY_TODO_ID, plan.todoId)
                .putInt(TodoReminderWorker.KEY_OFFSET_HOURS, plan.offsetHours)
                .build()
            val request = OneTimeWorkRequestBuilder<TodoReminderWorker>()
                .setInitialDelay(plan.delayMillis, TimeUnit.MILLISECONDS)
                .addTag(TodoReminderPlanner.WORK_TAG)
                .setInputData(input)
                .build()
            workManager.enqueueUniqueWork(
                plan.uniqueWorkName,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
        AppLog.i("TodoReminder", "已重排待办提醒 ${plans.size} 条")
        return plans.size
    }

    fun cancelAll() {
        workManager.cancelAllWorkByTag(TodoReminderPlanner.WORK_TAG)
        TodoLiveNotificationManager.cancelAll(appContext)
    }
}
