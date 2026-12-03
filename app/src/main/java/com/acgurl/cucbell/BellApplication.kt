package com.acgurl.cucbell

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 应用入口：注册通知渠道（设计 §8.3），初始化服务图并保障周期同步任务已注册。
 */
class BellApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        AppGraph.initialize(this)
        registerNotificationChannels()
        appScope.launch {
            AppGraph.syncScheduler.ensureScheduled(forceUpdate = false)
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
                CHANNEL_BACKGROUND_SYNC,
                getString(R.string.channel_background_sync),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    companion object {
        const val CHANNEL_REMINDERS = "reminders"
        const val CHANNEL_TODO_LIVE_UPDATES = "todo_live_updates"
        const val CHANNEL_BACKGROUND_SYNC = "background_sync"
    }
}
