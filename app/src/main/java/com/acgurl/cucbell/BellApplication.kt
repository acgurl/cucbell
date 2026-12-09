package com.acgurl.cucbell

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.acgurl.cucbell.util.AppLog

/**
 * 应用入口：注册通知渠道（设计 §8.3），初始化服务图并保障周期同步任务已注册。
 */
class BellApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        AppGraph.initialize(this)
        // 诊断日志越早接管越好：启动过程中的警告与后续的未捕获异常都要留痕
        AppGraph.diagnosticsLog.let { diagnostics ->
            AppLog.sink = diagnostics
            diagnostics.installCrashHandler()
        }
        registerNotificationChannels()
        appScope.launch {
            AppGraph.syncScheduler.ensureScheduled(forceUpdate = false)
            runCatching { AppGraph.courseReminderScheduler.reconcile() }
        }
    }

    private fun registerNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_REMINDERS,
                getString(R.string.channel_reminders),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TODO_LIVE_UPDATES,
                getString(R.string.channel_todo_live_updates),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = getString(R.string.channel_todo_live_updates_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_COURSE_LIVE_UPDATES,
                getString(R.string.channel_course_live_updates),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = getString(R.string.channel_course_live_updates_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_BACKGROUND_SYNC,
                getString(R.string.channel_background_sync),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TIMETABLE,
                getString(R.string.channel_timetable),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = getString(R.string.channel_timetable_desc)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_EXAM,
                getString(R.string.channel_exam),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = getString(R.string.channel_exam_desc)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_LIBRARY,
                getString(R.string.channel_library),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = getString(R.string.channel_library_desc)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CAMPUS,
                getString(R.string.channel_campus),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = getString(R.string.channel_campus_desc)
            },
        )
    }

    companion object {
        const val CHANNEL_REMINDERS = "reminders"
        const val CHANNEL_TODO_LIVE_UPDATES = "todo_live_updates"
        const val CHANNEL_COURSE_LIVE_UPDATES = "course_live_updates"
        const val CHANNEL_BACKGROUND_SYNC = "background_sync"
        const val CHANNEL_TIMETABLE = "timetable_updates"
        const val CHANNEL_EXAM = "exam_reminders"
        const val CHANNEL_LIBRARY = "library_reminders"
        const val CHANNEL_CAMPUS = "campus_updates"
    }
}
