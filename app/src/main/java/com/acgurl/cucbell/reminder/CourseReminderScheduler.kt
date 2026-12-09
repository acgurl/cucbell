package com.acgurl.cucbell.reminder

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import com.acgurl.cucbell.data.db.ClassEventDao
import com.acgurl.cucbell.data.settings.SettingsRepository
import com.acgurl.cucbell.reminder.workers.CourseReminderWorker
import com.acgurl.cucbell.util.AppLog
import com.acgurl.cucbell.util.Dates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * 课程实况提醒调度器。
 *
 * 设计红线与校园提醒一致：
 * - 只发系统通知 / WorkManager 单次任务，绝不写系统时钟闹钟；
 * - 只读本地课表缓存，不做任何上游写操作；
 * - 课程提醒不受夜间免打扰约束：早八课的 07:50 提醒正好落在 22:00–08:00 内，
 *   若套用免打扰会直接失效。
 */
class CourseReminderScheduler(
    context: Context,
    private val settingsRepository: SettingsRepository,
    private val classEventDao: ClassEventDao,
) {

    private val appContext = context.applicationContext
    private val workManager = WorkManager.getInstance(appContext)
    private val mutex = Mutex()

    /**
     * 重排未来 [WINDOW_DAYS] 天的课前/上课中/下课任务。
     * 同步完成、App 启动、设置变更与登出后调用；重复调用是幂等的。
     */
    suspend fun reconcile() = mutex.withLock {
        val settings = settingsRepository.current()
        if (!settings.notificationsEnabled || !settings.courseReminderEnabled) {
            workManager.cancelAllWorkByTag(TAG_COURSE)
            CourseLiveNotificationManager.cancelAll(appContext)
            return@withLock
        }

        val now = System.currentTimeMillis()
        val zoneId = ZoneId.systemDefault()
        val today = Dates.today(zoneId)
        val windowEndDate = Dates.format(LocalDate.now(zoneId).plusDays(WINDOW_DAYS.toLong()))
        val events = withContext(Dispatchers.IO) {
            classEventDao.getInDateRange(today, windowEndDate)
        }
        val windowEndEpoch = now + WINDOW_DAYS * DAY_MILLIS
        val tasks = CourseReminderPlanner.plan(
            events = events,
            nowEpoch = now,
            leadMinutes = settings.courseReminderLeadMinutes,
            windowEndEpoch = windowEndEpoch,
            zoneId = zoneId,
        )

        workManager.cancelAllWorkByTag(TAG_COURSE)
        for (task in tasks) {
            val delay = (task.triggerAtEpoch - now).coerceAtLeast(0L)
            val request = OneTimeWorkRequest.Builder(CourseReminderWorker::class.java)
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(
                    Data.Builder()
                        .putLong(CourseReminderWorker.KEY_EVENT_ID, task.eventId)
                        .putString(CourseReminderWorker.KEY_STAGE, task.stage.wireValue)
                        .putLong(ReminderDeliveryLog.PLANNED_AT_KEY, task.triggerAtEpoch)
                        .build(),
                )
                .addTag(TAG_COURSE)
                .build()
            workManager.enqueueUniqueWork(task.uniqueName, ExistingWorkPolicy.REPLACE, request)
        }

        CourseLiveNotificationManager.pruneStale(
            context = appContext,
            activeEventIds = events.map { it.id }.toSet(),
            nowEpoch = now,
        )
        AppLog.i(
            "CourseReminder",
            "已重排课程提醒 tasks=${tasks.size} events=${events.size} lead=${settings.courseReminderLeadMinutes}min",
        )
    }

    /** 关闭课程提醒或登出时清空任务与在屏通知。 */
    fun cancelAll() {
        workManager.cancelAllWorkByTag(TAG_COURSE)
        CourseLiveNotificationManager.cancelAll(appContext)
    }

    companion object {
        const val TAG_COURSE = "course_live"
        const val WINDOW_DAYS = 3
        private const val DAY_MILLIS = 24L * 60L * 60L * 1000L
    }
}