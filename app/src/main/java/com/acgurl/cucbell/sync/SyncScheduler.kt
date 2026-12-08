package com.acgurl.cucbell.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.acgurl.cucbell.data.settings.SettingsRepository
import com.acgurl.cucbell.sync.workers.SyncWorker
import com.acgurl.cucbell.util.AppLog
import java.util.concurrent.TimeUnit

/**
 * 后台周期同步调度器（设计 §5.3）：唯一名 `sync_periodic`，约束 `NETWORK_CONNECTED`。
 */
class SyncScheduler(
    context: Context,
    private val settingsRepository: SettingsRepository,
) {

    private val workManager = WorkManager.getInstance(context.applicationContext)

    suspend fun ensureScheduled(forceUpdate: Boolean = false) {
        val settings = settingsRepository.current()
        val intervalHours = settings.syncIntervalHours.toLong().coerceIn(3L, 12L)
        val networkType = if (settings.syncWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(intervalHours, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        val policy = if (forceUpdate) {
            ExistingPeriodicWorkPolicy.UPDATE
        } else {
            ExistingPeriodicWorkPolicy.KEEP
        }
        workManager.enqueueUniquePeriodicWork(UNIQUE_WORK_NAME, policy, request)
        AppLog.i("SyncScheduler", "已注册周期同步任务 interval=${intervalHours}h policy=$policy")
    }

    fun cancelPeriodic() {
        workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
    }

    companion object {
        const val UNIQUE_WORK_NAME = "sync_periodic"
    }
}
