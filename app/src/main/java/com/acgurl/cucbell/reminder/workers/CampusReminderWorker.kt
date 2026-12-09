package com.acgurl.cucbell.reminder.workers

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.BellApplication
import com.acgurl.cucbell.MainActivity
import com.acgurl.cucbell.R
import com.acgurl.cucbell.reminder.ReminderDeliveryLog
import com.acgurl.cucbell.reminder.recordDelivery
import com.acgurl.cucbell.util.AppLog

/**
 * 单次本地提醒（考试 / 借阅到期）。
 *
 * 时间点由 [com.acgurl.cucbell.reminder.CampusReminderScheduler] 用 WorkManager 排好，
 * 这里只负责在到点时检查开关并投递通知，失败不重试（下一次心跳会重新排）。
 */
class CampusReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        AppGraph.initialize(applicationContext)
        val kind = inputData.getString(KEY_KIND) ?: return Result.success()
        val settings = AppGraph.settingsRepository.current()
        if (!settings.notificationsEnabled) return Result.success()
        val enabled = when (kind) {
            KIND_EXAM -> settings.examRemindersEnabled
            KIND_LIBRARY -> settings.libraryDueRemindersEnabled
            KIND_TIMETABLE -> settings.timetableChangeEnabled
            else -> true
        }
        if (!enabled) return Result.success()

        val title = inputData.getString(KEY_TITLE)?.takeIf { it.isNotBlank() } ?: return Result.success()
        val body = inputData.getString(KEY_BODY).orEmpty()
        val channel = when (kind) {
            KIND_EXAM -> BellApplication.CHANNEL_EXAM
            KIND_LIBRARY -> BellApplication.CHANNEL_LIBRARY
            else -> BellApplication.CHANNEL_TIMETABLE
        }
        val tab = when (kind) {
            KIND_EXAM -> MainActivity.TAB_EXAMS
            KIND_LIBRARY -> MainActivity.TAB_CAMPUS_LIBRARY
            else -> MainActivity.TAB_TIMETABLE
        }
        val dedup = inputData.getString(KEY_DEDUP)?.takeIf { it.isNotBlank() }
        val notificationId = (dedup ?: "$title|$body").hashCode() and 0x7fffffff
        val deliveryKind = when (kind) {
            KIND_EXAM -> ReminderDeliveryLog.KIND_EXAM
            KIND_LIBRARY -> ReminderDeliveryLog.KIND_LIBRARY
            else -> ReminderDeliveryLog.KIND_TIMETABLE
        }
        AppGraph.reminderPersistence.recordDelivery(
            deliveryKind,
            inputData.getLong(ReminderDeliveryLog.PLANNED_AT_KEY, 0L),
        )
        if (postNotification(title, body, channel, tab, notificationId)) {
            dedup?.let { key ->
                AppGraph.reminderPersistence.update { state ->
                    state.copy(
                        postedReminderKeys = (state.postedReminderKeys + key)
                            .distinct()
                            .takeLast(MAX_DEDUP_KEYS),
                    )
                }
            }
        }
        return Result.success()
    }

    private fun postNotification(
        title: String,
        body: String,
        channel: String,
        tab: String,
        notificationId: Int,
    ): Boolean {
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_NAV_TAB, tab)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(applicationContext, channel)
            .setSmallIcon(R.drawable.ic_status_off)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        return runCatching {
            NotificationManagerCompat.from(applicationContext).notify(notificationId, notification)
            true
        }.onFailure { AppLog.w("CampusReminder", "发送提醒失败", it) }
            .getOrDefault(false)
    }

    companion object {
        const val KEY_KIND = "reminder_kind"
        const val KEY_TITLE = "reminder_title"
        const val KEY_BODY = "reminder_body"
        const val KEY_DEDUP = "reminder_dedup"
        const val KIND_EXAM = "exam"
        const val KIND_LIBRARY = "library"
        const val KIND_TIMETABLE = "timetable"
        private const val MAX_DEDUP_KEYS = 200
    }
}