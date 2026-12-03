package com.acgurl.cucbell.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 处理待办实况通知上的快捷操作（如「我知道了」关闭持续实况卡片）。
 */
class TodoLiveActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DISMISS_TODO_LIVE) return
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        if (notificationId != -1) {
            TodoLiveNotificationManager.dismiss(context.applicationContext, notificationId)
        }
    }

    companion object {
        const val ACTION_DISMISS_TODO_LIVE = "com.acgurl.cucbell.action.DISMISS_TODO_LIVE"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }
}
