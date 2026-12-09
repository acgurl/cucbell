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
import com.acgurl.cucbell.BuildConfig
import com.acgurl.cucbell.data.settings.AlarmMode
import com.acgurl.cucbell.data.settings.AppSettings
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.reminder.CourseLiveNotificationManager
import com.acgurl.cucbell.reminder.TodoLiveNotificationManager
import com.acgurl.cucbell.util.Dates
import com.acgurl.cucbell.update.AppRelease
import com.acgurl.cucbell.update.UpdateInstaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString
import java.io.File
import java.time.LocalDateTime

/** 应用内更新状态机：检查 → 发现新版本 → 下载 → 调起系统安装。 */
sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class Available(val release: AppRelease) : UpdateUiState
    data class Downloading(
        val release: AppRelease,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateUiState

    data class Ready(
        val release: AppRelease,
        val file: File,
        val needsPermission: Boolean = false,
    ) : UpdateUiState

    data class Failed(val message: String, val release: AppRelease? = null) : UpdateUiState
}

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
    private val updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)

    /** 更新状态单独暴露，设置页用一个弹窗承接检查、下载与安装进度。 */
    val update: StateFlow<UpdateUiState> = updateState.asStateFlow()

    private var updateJob: Job? = null
    private var installJob: Job? = null
    private var awaitingInstallPermission = false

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
        // 从「安装未知应用」授权页返回后，若已授权则继续上次的安装，不必让用户重新下载。
        if (awaitingInstallPermission && UpdateInstaller.canInstall(context)) {
            awaitingInstallPermission = false
            installUpdate()
        }
    }

    fun checkForUpdate() {
        if (updateJob?.isActive == true || installJob?.isActive == true) return
        updateJob = viewModelScope.launch {
            updateState.value = UpdateUiState.Checking
            runCatching { AppGraph.updateClient.checkForUpdate(BuildConfig.VERSION_NAME) }
                .onSuccess { release ->
                    if (release == null) {
                        updateState.value = UpdateUiState.Idle
                        messageState.value = appString(
                            R.string.update_already_latest,
                            BuildConfig.VERSION_NAME,
                        )
                    } else {
                        updateState.value = UpdateUiState.Available(release)
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    updateState.value = UpdateUiState.Idle
                    messageState.value = appString(
                        R.string.update_check_failed,
                        updateErrorMessage(error),
                    )
                }
        }
    }

    fun downloadUpdate() {
        val release = when (val current = updateState.value) {
            is UpdateUiState.Available -> current.release
            is UpdateUiState.Failed -> current.release
            else -> null
        } ?: return
        if (updateJob?.isActive == true) return
        updateJob = viewModelScope.launch {
            updateState.value = UpdateUiState.Downloading(release, 0L, release.apkSize)
            runCatching {
                AppGraph.updateDownloader.download(getApplication(), release) { progress ->
                    updateState.value = UpdateUiState.Downloading(
                        release = release,
                        downloadedBytes = progress.downloadedBytes,
                        totalBytes = progress.totalBytes,
                    )
                }
            }.onSuccess { file ->
                updateState.value = UpdateUiState.Ready(release, file)
                installUpdate()
            }.onFailure { error ->
                if (error is CancellationException) throw error
                updateState.value = UpdateUiState.Failed(
                    appString(R.string.update_download_failed, updateErrorMessage(error)),
                    release,
                )
            }
        }
    }

    fun installUpdate() {
        val ready = updateState.value as? UpdateUiState.Ready ?: return
        if (installJob?.isActive == true) return
        installJob = viewModelScope.launch(Dispatchers.IO) {
            when (val result = UpdateInstaller.install(getApplication(), ready.file)) {
                UpdateInstaller.Result.Started -> {
                    updateState.value = UpdateUiState.Idle
                    ready.file.delete()
                    messageState.value = appString(R.string.update_install_started)
                }
                UpdateInstaller.Result.NeedsPermission -> {
                    updateState.value = ready.copy(needsPermission = true)
                }
                is UpdateInstaller.Result.Failed -> {
                    updateState.value = UpdateUiState.Failed(
                        appString(R.string.update_install_failed, result.message),
                        ready.release,
                    )
                }
            }
        }
    }

    fun requestInstallPermission(context: Context) {
        awaitingInstallPermission = true
        UpdateInstaller.openInstallPermissionSettings(context)
    }

    fun dismissUpdate() {
        updateJob?.cancel()
        updateJob = null
        (updateState.value as? UpdateUiState.Ready)?.file?.delete()
        updateState.value = UpdateUiState.Idle
    }

    private fun updateErrorMessage(error: Throwable): String = when (error) {
        is UpstreamException.UpstreamFailure ->
            error.message?.takeIf { it.isNotBlank() } ?: appString(R.string.update_network_error)
        else -> appString(R.string.update_network_error)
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
            AppGraph.courseReminderScheduler.reconcile()
        }
    }

    fun setSyncWifiOnly(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setSyncWifiOnly(enabled)
            AppGraph.syncScheduler.ensureScheduled(forceUpdate = true)
        }
    }

    fun setTimetableChangeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setTimetableChangeEnabled(enabled)
        }
    }

    fun setExamRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setExamRemindersEnabled(enabled)
            if (!enabled) AppGraph.campusReminderScheduler.cancelExamReminders()
        }
    }

    fun setLibraryDueRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setLibraryDueRemindersEnabled(enabled)
            if (!enabled) AppGraph.campusReminderScheduler.cancelLibraryReminders()
        }
    }

    fun setCampusNoticesEnabled(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setCampusNoticesEnabled(enabled)
        }
    }

    fun setCardLowBalanceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setCardLowBalanceEnabled(enabled)
        }
    }

    fun setCardLowBalanceYuan(yuan: Int) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setCardLowBalanceYuan(yuan)
        }
    }

    fun setInetTrafficAlertEnabled(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setInetTrafficAlertEnabled(enabled)
        }
    }

    fun setInetTrafficAlertPercent(percent: Int) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setInetTrafficAlertPercent(percent)
        }
    }

    fun setQuietHoursEnabled(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setQuietHoursEnabled(enabled)
        }
    }

    fun setQuietHours(startHour: Int, endHour: Int) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setQuietHours(startHour, endHour)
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

    fun setCourseReminderEnabled(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setCourseReminderEnabled(enabled)
            if (enabled) {
                AppGraph.courseReminderScheduler.reconcile()
            } else {
                AppGraph.courseReminderScheduler.cancelAll()
            }
        }
    }

    fun setCourseReminderLeadMinutes(minutes: Int) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setCourseReminderLeadMinutes(minutes)
            AppGraph.courseReminderScheduler.reconcile()
        }
    }

    fun sendCourseLivePreview(context: Context) {
        val start = LocalDateTime.now().plusMinutes(10)
        val end = start.plusMinutes(45)
        val preview = ClassEventEntity(
            id = -1L,
            teachingClassId = "preview",
            xnxqdm = "preview",
            courseName = "课程实况预览",
            displayName = "课程实况预览",
            date = Dates.format(start.toLocalDate()),
            startTime = Dates.formatTime(start.toLocalTime()),
            endTime = Dates.formatTime(end.toLocalTime()),
            startPeriod = 1,
            endPeriod = 1,
            room = "预览教室",
            teacher = null,
            weekNo = 0,
            weekday = start.dayOfWeek.value,
            isAdjusted = false,
        )
        val result = CourseLiveNotificationManager.postLead(
            context = context,
            event = preview,
            leadMinutes = 10,
        )
        messageState.value = if (result.posted) {
            appString(R.string.settings_course_reminder_preview_sent)
        } else {
            appString(R.string.settings_course_reminder_preview_failed)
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
            AppGraph.campusReminderScheduler.cancelAll()
            AppGraph.courseReminderScheduler.cancelAll()
            AppGraph.reminderPersistence.clear()
            AppGraph.syncScheduler.cancelPeriodic()
            AppGraph.bkjwClient.clearSessionCache()
            AppGraph.lmsClient.clearSessionCache()
            AppGraph.cardClient.clearSessionCache()
            AppGraph.portalClient.clearSessionCache()
            AppGraph.messageClient.clearSessionCache()
            AppGraph.identityQrCodeClient.clearSessionCache()
            AppGraph.classroomClient.clearSessionCache()
            AppGraph.librarySeatClient.clearSessionCache()
            AppGraph.librarySpaceClient.clearSessionCache()
            AppGraph.activityClient.clearSessionCache()
            AppGraph.todoDetailRepository.clearCache()
            AppGraph.campusRepository.clearAll()
            AppGraph.academicRepository.clearAll()
            AppGraph.lmsCourseRepository.clearAll()
            AppGraph.activityRepository.clearAll()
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
