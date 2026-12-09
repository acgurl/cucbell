package com.acgurl.cucbell.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class AlarmMode(val wireValue: String) {
    ROLLING("rolling"),
    WEEKLY("weekly"),
    ;

    companion object {
        fun fromWire(value: String?): AlarmMode =
            entries.firstOrNull { it.wireValue == value } ?: ROLLING
    }
}

/**
 * 全部用户设置项（设计 §7.2）。
 */
data class AppSettings(
    val alarmThresholdTime: String = "09:00",
    val alarmLeadMinutes: Int = 45,
    val alarmWindowDays: Int = 7,
    val alarmMode: AlarmMode = AlarmMode.ROLLING,
    val todoReminderOffsets: List<Int> = listOf(24, 1),
    val todoLiveUpdatesEnabled: Boolean = true,
    val todoAlarmGrade: Boolean = false,
    val courseReminderEnabled: Boolean = true,
    val courseReminderLeadMinutes: Int = 10,
    val syncIntervalHours: Int = 6,
    val notificationsEnabled: Boolean = true,
    val syncWifiOnly: Boolean = false,
    val timetableChangeEnabled: Boolean = true,
    val examRemindersEnabled: Boolean = true,
    val libraryDueRemindersEnabled: Boolean = true,
    val campusNoticesEnabled: Boolean = true,
    val cardLowBalanceEnabled: Boolean = true,
    val cardLowBalanceYuan: Int = 20,
    val inetTrafficAlertEnabled: Boolean = true,
    val inetTrafficAlertPercent: Int = 10,
    val quietHoursEnabled: Boolean = true,
    val quietHoursStart: Int = 22,
    val quietHoursEnd: Int = 8,
    val dynamicColor: Boolean = true,
)

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "cucbell_settings")

/**
 * DataStore 偏好仓库（设计 §7.2）。
 */
class SettingsRepository(context: Context) {

    private val dataStore = context.applicationContext.settingsDataStore

    val settings: Flow<AppSettings> = dataStore.data.map { prefs -> prefs.toAppSettings() }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setAlarmThresholdTime(time: String) {
        dataStore.edit { it[KEY_ALARM_THRESHOLD_TIME] = time }
    }

    suspend fun setAlarmLeadMinutes(minutes: Int) {
        dataStore.edit { it[KEY_ALARM_LEAD_MINUTES] = minutes.coerceIn(10, 120) }
    }

    suspend fun setAlarmWindowDays(days: Int) {
        val valid = if (days == 14) 14 else 7
        dataStore.edit { it[KEY_ALARM_WINDOW_DAYS] = valid }
    }

    suspend fun setAlarmMode(mode: AlarmMode) {
        dataStore.edit { it[KEY_ALARM_MODE] = mode.wireValue }
    }

    suspend fun setTodoReminderOffsets(offsetsHours: List<Int>) {
        val cleaned = offsetsHours.filter { it > 0 }.distinct().sortedDescending()
        dataStore.edit { it[KEY_TODO_REMINDER_OFFSETS] = cleaned.joinToString(",") }
    }

    suspend fun setTodoAlarmGrade(enabled: Boolean) {
        dataStore.edit { it[KEY_TODO_ALARM_GRADE] = enabled }
    }

    suspend fun setTodoLiveUpdatesEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_TODO_LIVE_UPDATES_ENABLED] = enabled }
    }

    suspend fun setCourseReminderEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_COURSE_REMINDER_ENABLED] = enabled }
    }

    suspend fun setCourseReminderLeadMinutes(minutes: Int) {
        dataStore.edit { it[KEY_COURSE_REMINDER_LEAD_MINUTES] = minutes.coerceIn(5, 30) }
    }

    suspend fun setSyncIntervalHours(hours: Int) {
        val valid = if (hours in listOf(3, 6, 12)) hours else 6
        dataStore.edit { it[KEY_SYNC_INTERVAL_HOURS] = valid }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setSyncWifiOnly(enabled: Boolean) {
        dataStore.edit { it[KEY_SYNC_WIFI_ONLY] = enabled }
    }

    suspend fun setTimetableChangeEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_TIMETABLE_CHANGE_ENABLED] = enabled }
    }

    suspend fun setExamRemindersEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_EXAM_REMINDERS_ENABLED] = enabled }
    }

    suspend fun setLibraryDueRemindersEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_LIBRARY_DUE_REMINDERS_ENABLED] = enabled }
    }

    suspend fun setCampusNoticesEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_CAMPUS_NOTICES_ENABLED] = enabled }
    }

    suspend fun setCardLowBalanceEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_CARD_LOW_BALANCE_ENABLED] = enabled }
    }

    /** 低余额提醒阈值（元），范围与设置页候选项一致。 */
    suspend fun setCardLowBalanceYuan(yuan: Int) {
        dataStore.edit { it[KEY_CARD_LOW_BALANCE_YUAN] = yuan.coerceIn(5, 200) }
    }

    suspend fun setInetTrafficAlertEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_INET_TRAFFIC_ALERT_ENABLED] = enabled }
    }

    /** 流量不足提醒阈值（剩余百分比）。 */
    suspend fun setInetTrafficAlertPercent(percent: Int) {
        dataStore.edit { it[KEY_INET_TRAFFIC_ALERT_PERCENT] = percent.coerceIn(5, 50) }
    }

    suspend fun setQuietHoursEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_QUIET_HOURS_ENABLED] = enabled }
    }

    /** 免打扰时段（整点）。起止相同表示时段为空，相当于不屏蔽任何时刻。 */
    suspend fun setQuietHours(startHour: Int, endHour: Int) {
        dataStore.edit {
            it[KEY_QUIET_HOURS_START] = startHour.coerceIn(0, 23)
            it[KEY_QUIET_HOURS_END] = endHour.coerceIn(0, 23)
        }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled }
    }

    /** 待办提醒计划指纹：内容未变化且距上次重排不久时，跳过 WorkManager 全量重排。 */
    suspend fun todoReminderFingerprint(): String? =
        dataStore.data.first()[KEY_TODO_REMINDER_FINGERPRINT]

    suspend fun lastTodoReminderRescheduleAt(): Long =
        dataStore.data.first()[KEY_TODO_REMINDER_RESCHEDULED_AT] ?: 0L

    suspend fun setTodoReminderPlan(fingerprint: String, rescheduledAt: Long) {
        dataStore.edit {
            it[KEY_TODO_REMINDER_FINGERPRINT] = fingerprint
            it[KEY_TODO_REMINDER_RESCHEDULED_AT] = rescheduledAt
        }
    }

    private fun Preferences.toAppSettings(): AppSettings {
        val rawOffsets = this[KEY_TODO_REMINDER_OFFSETS]
        val offsets = if (rawOffsets == null) {
            listOf(24, 1)
        } else if (rawOffsets.isBlank()) {
            emptyList()
        } else {
            rawOffsets.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }.distinct().sortedDescending()
        }
        return AppSettings(
            alarmThresholdTime = this[KEY_ALARM_THRESHOLD_TIME] ?: "09:00",
            alarmLeadMinutes = this[KEY_ALARM_LEAD_MINUTES] ?: 45,
            alarmWindowDays = if (this[KEY_ALARM_WINDOW_DAYS] == 14) 14 else 7,
            alarmMode = AlarmMode.fromWire(this[KEY_ALARM_MODE]),
            todoReminderOffsets = offsets,
            todoLiveUpdatesEnabled = this[KEY_TODO_LIVE_UPDATES_ENABLED] ?: true,
            todoAlarmGrade = this[KEY_TODO_ALARM_GRADE] ?: false,
            courseReminderEnabled = this[KEY_COURSE_REMINDER_ENABLED] ?: true,
            courseReminderLeadMinutes = this[KEY_COURSE_REMINDER_LEAD_MINUTES]
                ?.coerceIn(5, 30) ?: 10,
            syncIntervalHours = this[KEY_SYNC_INTERVAL_HOURS]?.takeIf { it in listOf(3, 6, 12) } ?: 6,
            notificationsEnabled = this[KEY_NOTIFICATIONS_ENABLED] ?: true,
            syncWifiOnly = this[KEY_SYNC_WIFI_ONLY] ?: false,
            timetableChangeEnabled = this[KEY_TIMETABLE_CHANGE_ENABLED] ?: true,
            examRemindersEnabled = this[KEY_EXAM_REMINDERS_ENABLED] ?: true,
            libraryDueRemindersEnabled = this[KEY_LIBRARY_DUE_REMINDERS_ENABLED] ?: true,
            campusNoticesEnabled = this[KEY_CAMPUS_NOTICES_ENABLED] ?: true,
            cardLowBalanceEnabled = this[KEY_CARD_LOW_BALANCE_ENABLED] ?: true,
            cardLowBalanceYuan = (this[KEY_CARD_LOW_BALANCE_YUAN] ?: 20).coerceIn(5, 200),
            inetTrafficAlertEnabled = this[KEY_INET_TRAFFIC_ALERT_ENABLED] ?: true,
            inetTrafficAlertPercent = (this[KEY_INET_TRAFFIC_ALERT_PERCENT] ?: 10).coerceIn(5, 50),
            quietHoursEnabled = this[KEY_QUIET_HOURS_ENABLED] ?: true,
            quietHoursStart = (this[KEY_QUIET_HOURS_START] ?: 22).coerceIn(0, 23),
            quietHoursEnd = (this[KEY_QUIET_HOURS_END] ?: 8).coerceIn(0, 23),
            dynamicColor = this[KEY_DYNAMIC_COLOR] ?: true,
        )
    }

    companion object {
        private val KEY_ALARM_THRESHOLD_TIME = stringPreferencesKey("alarm_threshold_time")
        private val KEY_ALARM_LEAD_MINUTES = intPreferencesKey("alarm_lead_minutes")
        private val KEY_ALARM_WINDOW_DAYS = intPreferencesKey("alarm_window_days")
        private val KEY_ALARM_MODE = stringPreferencesKey("alarm_mode")
        private val KEY_TODO_REMINDER_OFFSETS = stringPreferencesKey("todo_reminder_offsets")
        private val KEY_TODO_LIVE_UPDATES_ENABLED = booleanPreferencesKey("todo_live_updates_enabled")
        private val KEY_TODO_ALARM_GRADE = booleanPreferencesKey("todo_alarm_grade")
        private val KEY_COURSE_REMINDER_ENABLED = booleanPreferencesKey("course_reminder_enabled")
        private val KEY_COURSE_REMINDER_LEAD_MINUTES = intPreferencesKey("course_reminder_lead_minutes")
        private val KEY_SYNC_INTERVAL_HOURS = intPreferencesKey("sync_interval_hours")
        private val KEY_NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        private val KEY_SYNC_WIFI_ONLY = booleanPreferencesKey("sync_wifi_only")
        private val KEY_TIMETABLE_CHANGE_ENABLED = booleanPreferencesKey("timetable_change_enabled")
        private val KEY_EXAM_REMINDERS_ENABLED = booleanPreferencesKey("exam_reminders_enabled")
        private val KEY_LIBRARY_DUE_REMINDERS_ENABLED = booleanPreferencesKey("library_due_reminders_enabled")
        private val KEY_CAMPUS_NOTICES_ENABLED = booleanPreferencesKey("campus_notices_enabled")
        private val KEY_CARD_LOW_BALANCE_ENABLED = booleanPreferencesKey("card_low_balance_enabled")
        private val KEY_CARD_LOW_BALANCE_YUAN = intPreferencesKey("card_low_balance_yuan")
        private val KEY_INET_TRAFFIC_ALERT_ENABLED = booleanPreferencesKey("inet_traffic_alert_enabled")
        private val KEY_INET_TRAFFIC_ALERT_PERCENT = intPreferencesKey("inet_traffic_alert_percent")
        private val KEY_QUIET_HOURS_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        private val KEY_QUIET_HOURS_START = intPreferencesKey("quiet_hours_start")
        private val KEY_QUIET_HOURS_END = intPreferencesKey("quiet_hours_end")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val KEY_TODO_REMINDER_FINGERPRINT = stringPreferencesKey("todo_reminder_fingerprint")
        private val KEY_TODO_REMINDER_RESCHEDULED_AT = longPreferencesKey("todo_reminder_rescheduled_at")
    }
}
