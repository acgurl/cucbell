package com.acgurl.cucbell.reminder

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.acgurl.cucbell.BellApplication
import com.acgurl.cucbell.MainActivity
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.util.AppLog

/**
 * 课程「灵动岛 / 实况小窗」通知管理器。
 *
 * 与待办实况共用 Android 16 Promoted Ongoing 规范：
 * - `ProgressStyle` + `setOngoing(true)` + `setRequestPromotedOngoing(true)`；
 * - 不使用 RemoteViews、setColorized(true) 或 setGroupSummary(true)；
 * - 课前倒计时到上课，上课中倒计时到下课，均由系统 `setWhen` 计时器驱动，无需每分钟唤醒。
 */
object CourseLiveNotificationManager {

    const val EXTRA_EVENT_ID = "cucbell_live_course_event_id"
    const val EXTRA_STAGE = "cucbell_live_course_stage"
    const val EXTRA_START_AT_EPOCH = "cucbell_live_course_start_at"
    const val EXTRA_END_AT_EPOCH = "cucbell_live_course_end_at"

    private const val COLOR_SEGMENT_CALM = 0xFF2563EB.toInt()
    private const val COLOR_SEGMENT_SOON = 0xFFF59E0B.toInt()
    private const val COLOR_SEGMENT_URGENT = 0xFFDC2626.toInt()

    data class PostResult(
        val posted: Boolean,
        val liveUpdateRequested: Boolean,
        val systemPromotedAllowed: Boolean,
        val reason: String? = null,
    )

    fun postLead(
        context: Context,
        event: ClassEventEntity,
        leadMinutes: Int,
        nowEpoch: Long = System.currentTimeMillis(),
    ): PostResult = post(context, event, nowEpoch) {
        CourseLiveNotificationFormatter.buildLeadSpec(event, leadMinutes, nowEpoch)
    }

    fun postOngoing(
        context: Context,
        event: ClassEventEntity,
        nowEpoch: Long = System.currentTimeMillis(),
    ): PostResult = post(context, event, nowEpoch) {
        CourseLiveNotificationFormatter.buildOngoingSpec(event, nowEpoch)
    }

    private inline fun post(
        context: Context,
        event: ClassEventEntity,
        nowEpoch: Long,
        specFactory: () -> CourseLiveNotificationSpec?,
    ): PostResult {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            AppLog.w("CourseLive", "缺少 POST_NOTIFICATIONS 权限，跳过课程提醒 event=${event.id}")
            return PostResult(false, false, false, "missing_post_notifications")
        }
        val spec = specFactory() ?: return PostResult(false, false, false, "no_active_class")
        val liveUpdateRequested = TodoLiveNotificationManager.isLiveUpdateApiSupported()
        val contentIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_NAV_TAB, MainActivity.TAB_TIMETABLE)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            spec.notificationId,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissIntent = Intent(context, TodoLiveActionReceiver::class.java).apply {
            action = TodoLiveActionReceiver.ACTION_DISMISS_TODO_LIVE
            putExtra(TodoLiveActionReceiver.EXTRA_NOTIFICATION_ID, spec.notificationId)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            spec.notificationId xor 0x5A5A,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val extras = Bundle().apply {
            putLong(EXTRA_EVENT_ID, spec.eventId)
            putString(EXTRA_STAGE, spec.stage.wireValue)
            putLong(EXTRA_START_AT_EPOCH, spec.startAtEpoch)
            putLong(EXTRA_END_AT_EPOCH, spec.endAtEpoch)
        }

        val builder = NotificationCompat.Builder(context, BellApplication.CHANNEL_COURSE_LIVE_UPDATES)
            .setSmallIcon(R.drawable.ic_course_live)
            .setContentTitle(spec.title)
            .setContentText(spec.contentText)
            .setSubText(spec.subText)
            .setWhen(spec.countdownToEpoch)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(spec.timeoutAfterMillis)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent)
            .addExtras(extras)

        if (liveUpdateRequested) {
            builder
                .setOngoing(true)
                .setRequestPromotedOngoing(true)
                .setAutoCancel(false)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setStyle(buildProgressStyle(spec.progress))
                .addAction(0, context.getString(R.string.todo_live_action_open), contentPendingIntent)
                .addAction(0, context.getString(R.string.todo_live_action_dismiss), dismissPendingIntent)
        } else {
            builder
                .setOngoing(false)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setStyle(NotificationCompat.BigTextStyle().bigText(spec.expandedText))
                .addAction(0, context.getString(R.string.todo_live_action_open), contentPendingIntent)
        }

        val notification = builder.build()
        val systemPromotedAllowed = TodoLiveNotificationManager.canPostPromotedNotifications(context)
        val posted = runCatching {
            NotificationManagerCompat.from(context).notify(spec.notificationId, notification)
            true
        }.onFailure { error ->
            AppLog.w("CourseLive", "发送课程实况通知失败 id=${spec.notificationId}", error)
        }.getOrDefault(false)

        AppLog.i(
            "CourseLive",
            "投递课程提醒 event=${spec.eventId} stage=${spec.stage.wireValue} id=${spec.notificationId} " +
                "posted=$posted live=$liveUpdateRequested systemAllowed=$systemPromotedAllowed",
        )
        return PostResult(
            posted = posted,
            liveUpdateRequested = liveUpdateRequested,
            systemPromotedAllowed = systemPromotedAllowed,
            reason = if (posted) null else "notify_failed",
        )
    }

    fun cancel(context: Context, eventId: Long) {
        NotificationManagerCompat.from(context)
            .cancel(CourseLiveNotificationFormatter.notificationIdForEvent(eventId))
    }

    /** 取消所有课程实况通知；用于关闭开关、登出与重排。 */
    fun cancelAll(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            for (sbn in manager.activeNotifications) {
                val extras = sbn.notification.extras ?: continue
                if (extras.containsKey(EXTRA_EVENT_ID)) {
                    manager.cancel(sbn.tag, sbn.id)
                }
            }
        }
    }

    /**
     * 清理已结束、已删除或不在当前课表窗口内的课程通知。
     * 只处理本管理器投递的通知，避免误伤待办/考试实况。
     */
    fun pruneStale(
        context: Context,
        activeEventIds: Set<Long>,
        nowEpoch: Long = System.currentTimeMillis(),
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            for (sbn in manager.activeNotifications) {
                val extras = sbn.notification.extras ?: continue
                if (!extras.containsKey(EXTRA_EVENT_ID)) continue
                val eventId = extras.getLong(EXTRA_EVENT_ID, -1L)
                val endAt = extras.getLong(EXTRA_END_AT_EPOCH, 0L)
                if (eventId !in activeEventIds || endAt <= nowEpoch) {
                    manager.cancel(sbn.tag, sbn.id)
                }
            }
        }
    }

    private fun buildProgressStyle(progress: Int): NotificationCompat.ProgressStyle {
        return NotificationCompat.ProgressStyle()
            .setStyledByProgress(true)
            .addProgressSegment(
                NotificationCompat.ProgressStyle.Segment(50).setColor(COLOR_SEGMENT_CALM),
            )
            .addProgressSegment(
                NotificationCompat.ProgressStyle.Segment(35).setColor(COLOR_SEGMENT_SOON),
            )
            .addProgressSegment(
                NotificationCompat.ProgressStyle.Segment(15).setColor(COLOR_SEGMENT_URGENT),
            )
            .setProgress(progress.coerceIn(0, CourseLiveNotificationFormatter.PROGRESS_MAX))
    }
}