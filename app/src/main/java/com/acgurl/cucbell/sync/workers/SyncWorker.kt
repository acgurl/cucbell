package com.acgurl.cucbell.sync.workers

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
import com.acgurl.cucbell.util.AppLog
import com.acgurl.cucbell.util.catchingNonCancellation
import com.acgurl.cucbell.widget.CucBellWidgetProvider
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 周期后台同步 Worker（设计 §5.3 / §6.4 / §8.3）。
 * - 后台发现会话过期或待写入闹钟时，在静默渠道 background_sync 提示；
 * - 遇到纯网络异常时返回 Result.retry() 交由 WorkManager 指数退避。
 */
class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        AppGraph.initialize(applicationContext)
        val store = AppGraph.cookieStore
        store.ensureLoaded()
        if (!store.hasSsoToken()) {
            AppLog.i("SyncWorker", "未登录（无 SSO Cookie），跳过后台同步")
            return Result.success()
        }

        val report = AppGraph.syncCoordinator.fullSync(activityContext = null)
        val settings = AppGraph.settingsRepository.current()
        val syncFailureCount = runCatching {
            AppGraph.reminderPersistence.update { state ->
                state.copy(
                    syncFailureCount = if (report.hasNetworkError) state.syncFailureCount + 1 else 0,
                    // 只有后台任务真的跑成功一次，才能证明系统没有把后台掐掉
                    lastBackgroundSyncAt = if (report.timetableOk || report.todosOk) {
                        System.currentTimeMillis()
                    } else {
                        state.lastBackgroundSyncAt
                    },
                )
            }.syncFailureCount
        }.getOrDefault(0)

        // 课表变更 / 新学期：由本地提醒调度器按免打扰时段投递。
        catchingNonCancellation { AppGraph.campusReminderScheduler.handleSyncReport(report) }

        // 校园心跳：公告、消息、低余额、流量、考试与借阅提醒。
        catchingNonCancellation {
            withTimeoutOrNull(4L * 60_000L) {
                AppGraph.campusReminderScheduler.refreshAndNotify()
            }
        }

        // 数据刷新后同步桌面小组件（即使没有添加也只是一次空查询）。
        CucBellWidgetProvider.refreshAll(applicationContext)

        if (settings.notificationsEnabled) {
            if (report.needsRenew) {
                postBackgroundNotice(
                    id = NOTICE_ID_RENEW,
                    title = applicationContext.getString(R.string.notify_renew_title),
                    text = applicationContext.getString(R.string.notify_renew_body),
                )
            } else if (report.hasNetworkError &&
                (syncFailureCount == 3 || (syncFailureCount > 3 && syncFailureCount % 12 == 0))
            ) {
                postBackgroundNotice(
                    id = NOTICE_ID_SYNC_FAILURE,
                    title = applicationContext.getString(
                        R.string.notify_sync_failure_title,
                        syncFailureCount,
                    ),
                    text = applicationContext.getString(R.string.notify_sync_failure_body),
                )
            } else if (report.newlyPendingAlarms > 0) {
                postBackgroundNotice(
                    id = NOTICE_ID_PENDING_ALARM,
                    title = applicationContext.getString(R.string.notify_pending_alarm_title, report.pendingAlarms),
                    text = applicationContext.getString(R.string.notify_pending_alarm_body),
                )
            }
        }

        return if (!report.timetableOk && !report.todosOk && report.hasNetworkError) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    private fun postBackgroundNotice(id: Int, title: String, text: String) {
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(applicationContext, BellApplication.CHANNEL_BACKGROUND_SYNC)
            .setSmallIcon(R.drawable.ic_status_off)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        runCatching { NotificationManagerCompat.from(applicationContext).notify(id, notification) }
    }

    companion object {
        private const val NOTICE_ID_RENEW = 4101
        private const val NOTICE_ID_PENDING_ALARM = 4102
        private const val NOTICE_ID_SYNC_FAILURE = 4103
    }
}
