package com.acgurl.cucbell.ui.settings

import com.acgurl.cucbell.sync.*

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.webkit.CookieManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.data.settings.AlarmMode
import com.acgurl.cucbell.data.settings.AppSettings
import com.acgurl.cucbell.reminder.TodoLiveNotificationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

/**
 * 设置页 ViewModel（设计 §7.2 / §8.1 / §9.2 / M5）。
 */
class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    data class SettingsUiState(
        val settings: AppSettings = AppSettings(),
        val notificationGranted: Boolean = false,
        val liveUpdateSupported: Boolean = TodoLiveNotificationManager.isLiveUpdateApiSupported(),
        val liveUpdatePromotedAllowed: Boolean = false,
        val loggedOut: Boolean = false,
        val message: String? = null,
    )

    private val notificationGrantedState = MutableStateFlow(
        ContextCompat.checkSelfPermission(application, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED,
    )
    private val liveUpdatePromotedAllowedState = MutableStateFlow(
        TodoLiveNotificationManager.canPostPromotedNotifications(application),
    )
    private val loggedOutState = MutableStateFlow(false)
    private val messageState = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        AppGraph.settingsRepository.settings,
        notificationGrantedState,
        liveUpdatePromotedAllowedState,
        loggedOutState,
        messageState,
    ) { settings, notificationGranted, liveUpdatePromotedAllowed, loggedOut, message ->
        SettingsUiState(
            settings = settings,
            notificationGranted = notificationGranted,
            liveUpdateSupported = TodoLiveNotificationManager.isLiveUpdateApiSupported(),
            liveUpdatePromotedAllowed = liveUpdatePromotedAllowed,
            loggedOut = loggedOut,
            message = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    fun refreshPermissionSnapshot(context: Context) {
        notificationGrantedState.value = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        liveUpdatePromotedAllowedState.value = TodoLiveNotificationManager.canPostPromotedNotifications(context)
    }

    fun setThresholdTime(time: String) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setAlarmThresholdTime(time)
            AppGraph.alarmLedgerManager.reconcile(writeToSystem = false)
        }
    }

    fun setLeadMinutes(minutes: Int) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setAlarmLeadMinutes(minutes)
            AppGraph.alarmLedgerManager.reconcile(writeToSystem = false)
        }
    }

    fun setAlarmMode(mode: AlarmMode) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setAlarmMode(mode)
            AppGraph.alarmLedgerManager.reconcile(writeToSystem = false)
        }
    }

    fun setWindowDays(days: Int) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setAlarmWindowDays(days)
            AppGraph.alarmLedgerManager.reconcile(writeToSystem = false)
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setNotificationsEnabled(enabled)
            AppGraph.todoReminderScheduler.rescheduleAll()
        }
    }

    fun toggleReminderOffset(hours: Int) {
        viewModelScope.launch {
            val current = AppGraph.settingsRepository.current().todoReminderOffsets.toMutableList()
            if (hours in current) {
                current.remove(hours)
            } else {
                current.add(hours)
            }
            AppGraph.settingsRepository.setTodoReminderOffsets(current)
            AppGraph.todoReminderScheduler.rescheduleAll()
        }
    }

    fun setTodoAlarmGrade(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setTodoAlarmGrade(enabled)
            AppGraph.alarmLedgerManager.reconcile(writeToSystem = false)
        }
    }

    fun setTodoLiveUpdatesEnabled(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setTodoLiveUpdatesEnabled(enabled)
            if (!enabled) {
                TodoLiveNotificationManager.cancelAll(getApplication())
            }
        }
    }

    fun sendLiveUpdatePreview(context: Context) {
        val result = TodoLiveNotificationManager.postPreview(context, liveUpdatesEnabled = true)
        messageState.value = when {
            result.reason == "missing_post_notifications" -> appString(R.string.ui_settings_045)
            !result.posted -> appString(R.string.ui_settings_046)
            result.liveUpdateRequested && result.systemPromotedAllowed -> appString(R.string.ui_settings_047)
            result.liveUpdateRequested -> appString(R.string.ui_settings_048)
            else -> appString(R.string.ui_settings_049)
        }
    }

    fun setSyncIntervalHours(hours: Int) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setSyncIntervalHours(hours)
            AppGraph.syncScheduler.ensureScheduled(forceUpdate = true)
            messageState.value = appString(R.string.ui_settings_050, hours)
        }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setDynamicColor(enabled)
        }
    }

    /** 完整登出清理链（设计 §8.1）：清理 [CUC] 闹钟 → 取消后台任务 → 清 Cookie → 清 Room 数据。 */
    fun logout(activityContext: Context?) {
        viewModelScope.launch {
            runCatching { AppGraph.alarmLedgerManager.dismissAllCuc(activityContext) }
            AppGraph.todoReminderScheduler.cancelAll()
            AppGraph.syncScheduler.cancelPeriodic()
            AppGraph.bkjwClient.clearSessionCache()
            AppGraph.lmsClient.clearSessionCache()
            AppGraph.cardClient.clearSessionCache()
            AppGraph.portalClient.clearSessionCache()
            AppGraph.messageClient.clearSessionCache()
            AppGraph.identityQrCodeClient.clearSessionCache()
            AppGraph.classroomClient.clearSessionCache()
            AppGraph.librarySeatClient.clearSessionCache()
            AppGraph.todoDetailRepository.clearCache()
            AppGraph.campusRepository.clearAll()
            AppGraph.academicRepository.clearAll()
            AppGraph.lmsCourseRepository.clearAll()
            AppGraph.cookieStore.clear()
            withContext(Dispatchers.IO) {
                runCatching {
                    val cm = CookieManager.getInstance()
                    cm.removeAllCookies(null)
                    cm.removeSessionCookies(null)
                    cm.flush()
                }
            }
            AppGraph.database.clearAllUserData()
            loggedOutState.value = true
        }
    }

    fun clearMessage() {
        messageState.value = null
    }
}
