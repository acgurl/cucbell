package com.acgurl.cucbell.reminder

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.acgurl.cucbell.BellApplication
import com.acgurl.cucbell.MainActivity
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.parsing.ExamItem
import com.acgurl.cucbell.util.AppLog

/**
 * Android 16+ 原生实况通知（Live Updates / 灵动岛胶囊）与 Android 15 高优先级浮动通知管理器。
 *
 * 严格遵循 Android 16 Promoted Ongoing 规范：
 * - 使用 `NotificationCompat.ProgressStyle` + `setOngoing(true)` + `setRequestPromotedOngoing(true)`；
 * - 不使用 `RemoteViews`、`setColorized(true)` 或 `setGroupSummary(true)`，以确保系统允许晋升为状态栏胶囊与锁屏实况卡片。
 */
object TodoLiveNotificationManager {

    const val EXTRA_TODO_ID = "cucbell_live_todo_id"
    const val EXTRA_EXAM_ID = "cucbell_live_exam_id"
    const val EXTRA_END_AT_EPOCH = "cucbell_live_end_at_epoch"
    const val EXTRA_IS_PREVIEW = "cucbell_live_is_preview"

    private const val COLOR_SEGMENT_CALM = 0xFF2563EB.toInt()
    private const val COLOR_SEGMENT_SOON = 0xFFF59E0B.toInt()
    private const val COLOR_SEGMENT_URGENT = 0xFFDC2626.toInt()

    data class PostResult(
        val posted: Boolean,
        val liveUpdateRequested: Boolean,
        val hasPromotableCharacteristics: Boolean,
        val systemPromotedAllowed: Boolean,
        val reason: String? = null,
    )

    fun isLiveUpdateApiSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

    fun canPostPromotedNotifications(context: Context): Boolean =
        isLiveUpdateApiSupported() && NotificationManagerCompat.from(context).canPostPromotedNotifications()

    fun postTodoReminder(
        context: Context,
        todo: TodoEntity,
        offsetHours: Int?,
        liveUpdatesEnabled: Boolean,
        nowEpoch: Long = System.currentTimeMillis(),
        notificationIdOverride: Int? = null,
        isPreview: Boolean = false,
    ): PostResult {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            AppLog.w("TodoLive", "缺少 POST_NOTIFICATIONS 权限，跳过发送待办实况提醒 id=${todo.id}")
            return PostResult(
                posted = false,
                liveUpdateRequested = false,
                hasPromotableCharacteristics = false,
                systemPromotedAllowed = false,
                reason = "missing_post_notifications",
            )
        }

        val spec = TodoLiveNotificationFormatter.buildSpec(todo, offsetHours, nowEpoch)
            ?: return PostResult(
                posted = false,
                liveUpdateRequested = false,
                hasPromotableCharacteristics = false,
                systemPromotedAllowed = false,
                reason = "expired_or_no_deadline",
            )

        val notificationId = notificationIdOverride ?: spec.notificationId
        val contentIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_NAV_TAB, MainActivity.TAB_TODOS)
            if (!isPreview) {
                putExtra(MainActivity.EXTRA_TODO_ID, todo.id)
            }
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissIntent = Intent(context, TodoLiveActionReceiver::class.java).apply {
            action = TodoLiveActionReceiver.ACTION_DISMISS_TODO_LIVE
            putExtra(TodoLiveActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId xor 0x5A5A,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val requestLiveUpdate = liveUpdatesEnabled && isLiveUpdateApiSupported()
        val channelId = if (liveUpdatesEnabled) {
            BellApplication.CHANNEL_TODO_LIVE_UPDATES
        } else {
            BellApplication.CHANNEL_REMINDERS
        }

        val extras = Bundle().apply {
            putLong(EXTRA_TODO_ID, todo.id)
            putLong(EXTRA_END_AT_EPOCH, spec.endAtEpoch)
            putBoolean(EXTRA_IS_PREVIEW, isPreview)
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_todo_live)
            .setContentTitle(spec.title)
            .setContentText(spec.contentText)
            .setWhen(spec.endAtEpoch)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(spec.timeoutAfterMillis)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(false)
            .setContentIntent(contentPendingIntent)
            .addExtras(extras)

        spec.courseName?.let { builder.setSubText(it) }

        if (requestLiveUpdate) {
            // 禁止叠加 setColorized(true)、RemoteViews 或 setGroupSummary(true)，以免被系统取消实况晋升资格
            builder
                .setOngoing(true)
                .setRequestPromotedOngoing(true)
                .setAutoCancel(false)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setStyle(buildProgressStyle(spec.progress))
                .addAction(0, context.getString(R.string.todo_live_action_open), contentPendingIntent)
                .addAction(0, context.getString(R.string.todo_live_action_dismiss), dismissPendingIntent)
            spec.shortCriticalText?.let { builder.setShortCriticalText(it) }
        } else {
            builder
                .setOngoing(false)
                .setAutoCancel(true)
                .setPriority(
                    if (liveUpdatesEnabled) {
                        NotificationCompat.PRIORITY_HIGH
                    } else {
                        NotificationCompat.PRIORITY_DEFAULT
                    },
                )
                .setStyle(NotificationCompat.BigTextStyle().bigText(spec.expandedText))
        }

        val notification = builder.build()
        val promotable = NotificationCompat.hasPromotableCharacteristics(notification)
        val systemAllowed = canPostPromotedNotifications(context)

        val posted = runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            true
        }.onFailure { error ->
            AppLog.w("TodoLive", "发送待办实况通知失败 id=$notificationId", error)
        }.getOrDefault(false)

        AppLog.i(
            "TodoLive",
            "投递待办提醒 id=$notificationId posted=$posted requestLive=$requestLiveUpdate promotable=$promotable systemAllowed=$systemAllowed",
        )
        return PostResult(
            posted = posted,
            liveUpdateRequested = requestLiveUpdate,
            hasPromotableCharacteristics = promotable,
            systemPromotedAllowed = systemAllowed,
            reason = if (posted) null else "notify_failed",
        )
    }

    fun postExamReminder(
        context: Context,
        exam: ExamItem,
        liveUpdatesEnabled: Boolean,
        nowEpoch: Long = System.currentTimeMillis(),
    ): PostResult {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return PostResult(
                posted = false,
                liveUpdateRequested = false,
                hasPromotableCharacteristics = false,
                systemPromotedAllowed = false,
                reason = "missing_post_notifications",
            )
        }

        val spec = ExamLiveNotificationFormatter.buildSpec(exam, nowEpoch)
            ?: return PostResult(
                posted = false,
                liveUpdateRequested = false,
                hasPromotableCharacteristics = false,
                systemPromotedAllowed = false,
                reason = "expired_or_no_time",
            )

        val notificationId = spec.notificationId
        val contentIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_NAV_TAB, MainActivity.TAB_EXAMS)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissIntent = Intent(context, TodoLiveActionReceiver::class.java).apply {
            action = TodoLiveActionReceiver.ACTION_DISMISS_TODO_LIVE
            putExtra(TodoLiveActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId xor 0x5A5A,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val requestLiveUpdate = liveUpdatesEnabled && isLiveUpdateApiSupported()
        val channelId = if (liveUpdatesEnabled) {
            BellApplication.CHANNEL_TODO_LIVE_UPDATES
        } else {
            BellApplication.CHANNEL_REMINDERS
        }

        val extras = Bundle().apply {
            putString(EXTRA_EXAM_ID, exam.id)
            putLong(EXTRA_END_AT_EPOCH, spec.startAtEpoch)
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_todo_live)
            .setContentTitle(spec.title)
            .setContentText(spec.contentText)
            .setWhen(spec.startAtEpoch)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(spec.timeoutAfterMillis)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(false)
            .setContentIntent(contentPendingIntent)
            .addExtras(extras)

        spec.subText?.let { builder.setSubText(it) }

        if (requestLiveUpdate) {
            builder
                .setOngoing(true)
                .setRequestPromotedOngoing(true)
                .setAutoCancel(false)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setStyle(buildProgressStyle(spec.progress))
                .addAction(0, context.getString(R.string.todo_live_action_open), contentPendingIntent)
                .addAction(0, context.getString(R.string.todo_live_action_dismiss), dismissPendingIntent)
            spec.shortCriticalText?.let { builder.setShortCriticalText(it) }
        } else {
            builder
                .setOngoing(false)
                .setAutoCancel(true)
                .setPriority(
                    if (liveUpdatesEnabled) {
                        NotificationCompat.PRIORITY_HIGH
                    } else {
                        NotificationCompat.PRIORITY_DEFAULT
                    },
                )
                .setStyle(NotificationCompat.BigTextStyle().bigText(spec.expandedText))
        }

        val notification = builder.build()
        val promotable = NotificationCompat.hasPromotableCharacteristics(notification)
        val systemAllowed = canPostPromotedNotifications(context)

        val posted = runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            true
        }.onFailure { error ->
            AppLog.w("TodoLive", "发送考试实况通知失败 id=$notificationId", error)
        }.getOrDefault(false)

        return PostResult(
            posted = posted,
            liveUpdateRequested = requestLiveUpdate,
            hasPromotableCharacteristics = promotable,
            systemPromotedAllowed = systemAllowed,
            reason = if (posted) null else "notify_failed",
        )
    }

    fun postPreview(context: Context, liveUpdatesEnabled: Boolean = true): PostResult {
        val now = System.currentTimeMillis()
        val previewTodo = TodoEntity(
            id = -1L,
            courseName = context.getString(R.string.todo_live_preview_course),
            title = context.getString(R.string.todo_live_preview_title),
            endAtEpoch = now + 55L * 60_000L,
            lastSeenAt = now,
        )
        return postTodoReminder(
            context = context,
            todo = previewTodo,
            offsetHours = 1,
            liveUpdatesEnabled = liveUpdatesEnabled,
            nowEpoch = now,
            notificationIdOverride = TodoLiveNotificationFormatter.PREVIEW_NOTIFICATION_ID,
            isPreview = true,
        )
    }

    fun dismiss(context: Context, notificationId: Int) {
        NotificationManagerCompat.from(context).cancel(notificationId)
    }

    fun cancelAll(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            for (sbn in manager.activeNotifications) {
                val extras = sbn.notification.extras
                val isTodoLive = sbn.id == TodoLiveNotificationFormatter.PREVIEW_NOTIFICATION_ID ||
                    (extras?.containsKey(EXTRA_TODO_ID) == true) ||
                    (extras?.containsKey(EXTRA_EXAM_ID) == true)
                if (isTodoLive) {
                    manager.cancel(sbn.tag, sbn.id)
                }
            }
        }
    }

    fun pruneStale(
        context: Context,
        activeTodoIds: Set<Long>,
        nowEpoch: Long = System.currentTimeMillis(),
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            for (sbn in manager.activeNotifications) {
                val extras = sbn.notification.extras ?: continue
                if (!extras.containsKey(EXTRA_TODO_ID)) continue
                if (extras.getBoolean(EXTRA_IS_PREVIEW, false)) continue
                val todoId = extras.getLong(EXTRA_TODO_ID, -1L)
                val endAt = extras.getLong(EXTRA_END_AT_EPOCH, 0L)
                if (todoId !in activeTodoIds || endAt <= nowEpoch) {
                    manager.cancel(sbn.tag, sbn.id)
                }
            }
        }
    }

    fun openLiveUpdateSettings(context: Context) {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                add(
                    Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    },
                )
            }
            add(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                },
            )
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = "package:${context.packageName}".toUri()
                },
            )
        }
        for (intent in candidates) {
            if (context !is Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val launched = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return
        }
    }

    private fun buildProgressStyle(progress: Int): NotificationCompat.ProgressStyle {
        return NotificationCompat.ProgressStyle()
            .setStyledByProgress(true)
            .addProgressSegment(
                NotificationCompat.ProgressStyle.Segment(TodoLiveNotificationFormatter.SEGMENT_CALM_LENGTH)
                    .setColor(COLOR_SEGMENT_CALM),
            )
            .addProgressSegment(
                NotificationCompat.ProgressStyle.Segment(TodoLiveNotificationFormatter.SEGMENT_SOON_LENGTH)
                    .setColor(COLOR_SEGMENT_SOON),
            )
            .addProgressSegment(
                NotificationCompat.ProgressStyle.Segment(TodoLiveNotificationFormatter.SEGMENT_URGENT_LENGTH)
                    .setColor(COLOR_SEGMENT_URGENT),
            )
            .addProgressPoint(
                NotificationCompat.ProgressStyle.Point(TodoLiveNotificationFormatter.POINT_SOON)
                    .setColor(COLOR_SEGMENT_SOON),
            )
            .addProgressPoint(
                NotificationCompat.ProgressStyle.Point(TodoLiveNotificationFormatter.POINT_URGENT)
                    .setColor(COLOR_SEGMENT_URGENT),
            )
            .setProgress(progress.coerceIn(0, TodoLiveNotificationFormatter.PROGRESS_MAX))
    }
}
