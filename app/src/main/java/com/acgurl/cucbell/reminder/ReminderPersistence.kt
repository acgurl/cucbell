package com.acgurl.cucbell.reminder

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 本地提醒状态：只存“是否已经提醒过”的最小去重信息，不存正文。
 *
 * 校园公告/消息、低余额、流量、借阅与考试提醒都依赖这里的指纹做去重，
 * 避免每 6 小时的后台心跳重复打扰。
 */
@Serializable
data class ReminderState(
    val noticeInitialized: Boolean = false,
    val seenNoticeIds: List<String> = emptyList(),
    val messageInitialized: Boolean = false,
    val lastMessageUnreadTotal: Int = 0,
    val lastLowBalanceNotifyAt: Long = 0L,
    val lastTrafficNotifyAt: Long = 0L,
    val lastNoticeNotifyAt: Long = 0L,
    val lastCampusCheckAt: Long = 0L,
    val syncFailureCount: Int = 0,
    val postedReminderKeys: List<String> = emptyList(),
    /** 最近的提醒投递样本（计划时刻 / 实际时刻），用于统计延迟，见 [ReminderDeliveryLog]。 */
    val reminderDeliveries: List<ReminderDelivery> = emptyList(),
    /**
     * 最近一次由后台周期任务（SyncWorker，而非回前台或手动刷新）成功同步的时刻。
     * 系统拦掉后台任务时不会报错，只会「不执行」，所以要靠这个时刻判断后台是否真的在跑。
     */
    val lastBackgroundSyncAt: Long = 0L,
)

private val Context.reminderDataStore: DataStore<Preferences> by preferencesDataStore(name = "cucbell_reminders")

class ReminderPersistence(context: Context) {

    private val appContext = context.applicationContext
    private val key = stringPreferencesKey("reminder_state_json")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val mutex = Mutex()
    private var cached: ReminderState? = null

    suspend fun load(): ReminderState = mutex.withLock {
        cached ?: run {
            val raw = appContext.reminderDataStore.data.first()[key]
            val decoded = raw?.takeIf { it.isNotBlank() }
                ?.let { runCatching { json.decodeFromString<ReminderState>(it) }.getOrNull() }
                ?: ReminderState()
            cached = decoded
            decoded
        }
    }

    suspend fun update(transform: (ReminderState) -> ReminderState): ReminderState = mutex.withLock {
        val current = cached ?: appContext.reminderDataStore.data.first()[key]
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { json.decodeFromString<ReminderState>(it) }.getOrNull() }
            ?: ReminderState()
        val next = transform(current)
        cached = next
        val preferencesKey = key
        appContext.reminderDataStore.edit { prefs ->
            prefs[preferencesKey] = json.encodeToString(next)
        }
        next
    }

    suspend fun clear() = mutex.withLock {
        cached = ReminderState()
        val preferencesKey = key
        appContext.reminderDataStore.edit { prefs -> prefs.remove(preferencesKey) }
    }
}