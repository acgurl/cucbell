package com.acgurl.cucbell.ui.reminders

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.BuildConfig
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.AlarmLedgerEntity
import com.acgurl.cucbell.data.db.SyncStateEntity
import com.acgurl.cucbell.data.settings.AlarmMode
import com.acgurl.cucbell.reminder.BackgroundAccess
import com.acgurl.cucbell.reminder.ReminderDeliveryLog
import com.acgurl.cucbell.reminder.ReminderHealth
import com.acgurl.cucbell.reminder.ReminderHealthAction
import com.acgurl.cucbell.reminder.ReminderHealthInput
import com.acgurl.cucbell.reminder.ReminderHealthIssue
import com.acgurl.cucbell.reminder.ReminderLatencySummary
import com.acgurl.cucbell.reminder.TodoLiveNotificationManager
import com.acgurl.cucbell.reminder.UpcomingReminder
import com.acgurl.cucbell.reminder.UpcomingReminderKind
import com.acgurl.cucbell.reminder.UpcomingReminderPlanner
import com.acgurl.cucbell.ui.appString
import com.acgurl.cucbell.util.DiagnosticsExporter
import com.acgurl.cucbell.util.DiagnosticsReport
import com.acgurl.cucbell.util.DiagnosticsSnapshot
import com.acgurl.cucbell.util.Dates
import com.acgurl.cucbell.util.catchingNonCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/**
 * 「提醒与自检」页 ViewModel：提醒链路自检、投递延迟统计与即将提醒列表。
 */
class ReminderCenterViewModel(application: Application) : AndroidViewModel(application) {

    data class UiState(
        val issues: List<ReminderHealthIssue> = emptyList(),
        val latency: ReminderLatencySummary? = null,
        val sampleCount: Int = 0,
        val lastBackgroundSyncAt: Long = 0L,
        val upcoming: List<UpcomingReminder> = emptyList(),
        val exporting: Boolean = false,
        val syncing: Boolean = false,
        val message: String? = null,
    )

    /** 自检与延迟来自系统状态和 DataStore，不随 Room 变化，单独一条流按需刷新。 */
    private data class HealthSnapshot(
        val issues: List<ReminderHealthIssue> = emptyList(),
        val latency: ReminderLatencySummary? = null,
        val sampleCount: Int = 0,
        val lastBackgroundSyncAt: Long = 0L,
    )

    private val healthState = MutableStateFlow(HealthSnapshot())
    private val exportingState = MutableStateFlow(false)
    private val syncingState = MutableStateFlow(false)
    private val messageState = MutableStateFlow<String?>(null)

    private val db = AppGraph.database

    private val examsFlow = AppGraph.academicRepository.snapshot.map { snap ->
        snap.examSnapshot?.exams.orEmpty()
    }

    val uiState: StateFlow<UiState> = combine(
        db.todoDao().observeAll(),
        db.classEventDao().observeInDateRange(
            Dates.format(LocalDate.now()),
            Dates.format(LocalDate.now().plusDays(UPCOMING_HORIZON_DAYS)),
        ),
        examsFlow,
        AppGraph.settingsRepository.settings,
        combine(healthState, exportingState, syncingState, messageState) { health, exporting, syncing, message ->
            Snapshot(health, exporting, syncing, message)
        },
    ) { todos, events, exams, settings, extra ->
        val upcoming = UpcomingReminderPlanner.plan(
            nowEpoch = System.currentTimeMillis(),
            events = events,
            todos = todos,
            exams = exams,
            courseReminderEnabled = settings.notificationsEnabled && settings.courseReminderEnabled,
            courseLeadMinutes = settings.courseReminderLeadMinutes,
            todoOffsetsHours = if (settings.notificationsEnabled) settings.todoReminderOffsets else emptyList(),
            examRemindersEnabled = settings.examRemindersEnabled,
            horizonDays = UPCOMING_HORIZON_DAYS.toInt(),
        )
        UiState(
            issues = extra.health.issues,
            latency = extra.health.latency,
            sampleCount = extra.health.sampleCount,
            lastBackgroundSyncAt = extra.health.lastBackgroundSyncAt,
            upcoming = upcoming,
            exporting = extra.exporting,
            syncing = extra.syncing,
            message = extra.message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UiState(),
    )

    private data class Snapshot(
        val health: HealthSnapshot,
        val exporting: Boolean,
        val syncing: Boolean,
        val message: String?,
    )

    init {
        viewModelScope.launch {
            catchingNonCancellation { AppGraph.academicRepository.ensureLoaded() }
        }
    }

    /** 读取系统状态并重算自检结果；进入页面与从系统设置返回时各调一次。 */
    fun refreshHealth(context: Context) {
        viewModelScope.launch {
            val state = AppGraph.reminderPersistence.load()
            val settings = AppGraph.settingsRepository.current()
            val loggedIn = withContext(Dispatchers.IO) {
                AppGraph.cookieStore.ensureLoaded()
                AppGraph.cookieStore.hasSsoToken()
            }
            val input = ReminderHealthInput(
                loggedIn = loggedIn,
                notificationsEnabled = settings.notificationsEnabled,
                notificationGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED,
                liveUpdateSupported = TodoLiveNotificationManager.isLiveUpdateApiSupported(),
                liveUpdateAllowed = TodoLiveNotificationManager.canPostPromotedNotifications(context),
                batteryUnrestricted = BackgroundAccess.isBatteryUnrestricted(context),
                syncIntervalHours = settings.syncIntervalHours,
                lastBackgroundSyncAt = state.lastBackgroundSyncAt,
            )
            healthState.value = HealthSnapshot(
                issues = ReminderHealth.evaluate(input, System.currentTimeMillis()),
                latency = ReminderDeliveryLog.summarize(state.reminderDeliveries),
                sampleCount = state.reminderDeliveries.size,
                lastBackgroundSyncAt = state.lastBackgroundSyncAt,
            )
        }
    }

    fun openNotificationSettings(context: Context) {
        BackgroundAccess.start(context, BackgroundAccess.notificationSettingsIntent(context))
    }

    fun openBatterySettings(context: Context) {
        if (!BackgroundAccess.openBackgroundSettings(context)) {
            messageState.value = appString(R.string.reminder_background_page_unavailable)
        }
    }

    fun openBatteryOptimizationList(context: Context) {
        BackgroundAccess.start(context, BackgroundAccess.batterySettingsIntent())
    }

    /** 用户在前台主动同步一次：既是补救，也能立刻看到错误原因。 */
    fun syncNow(activityContext: Context?) {
        if (syncingState.value) return
        viewModelScope.launch {
            syncingState.value = true
            catchingNonCancellation { AppGraph.syncCoordinator.fullSync(activityContext) }
                .onSuccess { report ->
                    messageState.value = report.errorSummary?.let {
                        appString(R.string.reminder_sync_failed, it)
                    } ?: appString(R.string.reminder_sync_done)
                }
                .onFailure { error ->
                    messageState.value = appString(
                        R.string.reminder_sync_failed,
                        error.message ?: appString(R.string.ui_academic_051),
                    )
                }
            syncingState.value = false
        }
    }

    /** 组装并写出诊断包，写出成功后回调，由 UI 调起系统分享面板。 */
    fun exportDiagnostics(onReady: (File) -> Unit) {
        if (exportingState.value) return
        viewModelScope.launch {
            exportingState.value = true
            catchingNonCancellation {
                withContext(Dispatchers.IO) {
                    val report = buildReport()
                    AppGraph.diagnosticsLog.flush()
                    DiagnosticsExporter.write(getApplication(), report)
                }
            }.onSuccess { file -> onReady(file) }
                .onFailure { error ->
                    messageState.value = appString(
                        R.string.reminder_diagnostics_failed,
                        error.message ?: appString(R.string.ui_academic_051),
                    )
                }
            exportingState.value = false
        }
    }

    fun clearMessage() {
        messageState.value = null
    }

    private suspend fun buildReport(): String {
        val context = getApplication<Application>()
        val settings = AppGraph.settingsRepository.current()
        val reminderState = AppGraph.reminderPersistence.load()
        val syncStates = db.syncStateDao().observeAll().first().associate { it.key to it.value }
        val today = LocalDate.now()
        val events = db.classEventDao().getInDateRange(
            Dates.format(today),
            Dates.format(today.plusDays(UPCOMING_HORIZON_DAYS)),
        )
        val todos = db.todoDao().getAll()
        val ledger = db.alarmLedgerDao().getAll()
        AppGraph.academicRepository.ensureLoaded()
        val exams = AppGraph.academicRepository.snapshot.value.examSnapshot?.exams.orEmpty()
        val loggedIn = AppGraph.cookieStore.hasSsoToken()
        val upcoming = UpcomingReminderPlanner.plan(
            nowEpoch = System.currentTimeMillis(),
            events = events,
            todos = todos,
            exams = exams,
            courseReminderEnabled = settings.notificationsEnabled && settings.courseReminderEnabled,
            courseLeadMinutes = settings.courseReminderLeadMinutes,
            todoOffsetsHours = settings.todoReminderOffsets,
            examRemindersEnabled = settings.examRemindersEnabled,
            horizonDays = UPCOMING_HORIZON_DAYS.toInt(),
        )
        val latency = ReminderDeliveryLog.summarize(reminderState.reminderDeliveries)
        val isActive: (AlarmLedgerEntity) -> Boolean = {
            it.status == AlarmLedgerEntity.STATUS_WRITTEN || it.status == AlarmLedgerEntity.STATUS_PENDING
        }

        val snapshot = DiagnosticsSnapshot(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            generatedAtEpoch = System.currentTimeMillis(),
            settings = listOf(
                "通知总开关" to settings.notificationsEnabled.toString(),
                "课程提醒" to "${settings.courseReminderEnabled}，提前 ${settings.courseReminderLeadMinutes} 分钟",
                "待办提醒档位(小时)" to settings.todoReminderOffsets.joinToString(",").ifEmpty { "未选择" },
                "待办实况小窗" to settings.todoLiveUpdatesEnabled.toString(),
                "重要待办闹钟" to settings.todoAlarmGrade.toString(),
                "早八闹钟" to (
                    if (settings.alarmMode == AlarmMode.ROLLING) "滚动一次性" else "每周循环"
                    ) + "，阈值 ${settings.alarmThresholdTime}，提前 ${settings.alarmLeadMinutes} 分钟，" +
                    "窗口 ${settings.alarmWindowDays} 天",
                "课表变更提醒" to settings.timetableChangeEnabled.toString(),
                "考试提醒" to settings.examRemindersEnabled.toString(),
                "借阅到期提醒" to settings.libraryDueRemindersEnabled.toString(),
                "公告与消息提醒" to settings.campusNoticesEnabled.toString(),
                "校园卡低余额" to "${settings.cardLowBalanceEnabled}，阈值 ${settings.cardLowBalanceYuan} 元",
                "校园网流量不足" to "${settings.inetTrafficAlertEnabled}，阈值 ${settings.inetTrafficAlertPercent}%",
                "夜间免打扰" to "${settings.quietHoursEnabled}，" +
                    "${settings.quietHoursStart}:00–${settings.quietHoursEnd}:00",
                "后台同步间隔" to "${settings.syncIntervalHours} 小时",
                "仅 Wi-Fi 同步" to settings.syncWifiOnly.toString(),
                "系统通知权限" to (
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED
                    ).toString(),
                "实况通知权限" to TodoLiveNotificationManager.canPostPromotedNotifications(context).toString(),
                "电池无限制" to BackgroundAccess.isBatteryUnrestricted(context).toString(),
            ),
            sync = listOf(
                "统一认证会话" to if (loggedIn) "有效" else "已失效或未登录",
                "教务最近成功" to formatEpoch(syncStates[SyncStateEntity.KEY_BKJW_LAST_SYNC]),
                "畅课最近成功" to formatEpoch(syncStates[SyncStateEntity.KEY_LMS_LAST_SYNC]),
                "最近后台同步" to formatEpoch(reminderState.lastBackgroundSyncAt),
                "最近校园心跳" to formatEpoch(reminderState.lastCampusCheckAt),
                "连续网络失败次数" to reminderState.syncFailureCount.toString(),
                "统一认证需续期" to (syncStates[SyncStateEntity.KEY_NEEDS_RENEW] == "true").toString(),
                "最近同步错误" to (syncStates[SyncStateEntity.KEY_LAST_ERROR] ?: "无"),
            ),
            reminders = listOf(
                "未来 7 天已排提醒" to "课前 ${upcoming.count { it.kind == UpcomingReminderKind.COURSE }} · " +
                    "待办 ${upcoming.count { it.kind == UpcomingReminderKind.TODO }} · " +
                    "考试 ${upcoming.count { it.kind == UpcomingReminderKind.EXAM }}",
                "提醒延迟" to (
                    latency?.let {
                        "最近 ${it.count} 次：中位 ${it.medianSeconds} 秒，最长 ${it.maxSeconds} 秒，" +
                            "迟到 ${it.delayedCount} 次"
                    } ?: "暂无投递样本"
                    ),
                "系统时钟闹钟" to "已写入 ${ledger.count { it.status == AlarmLedgerEntity.STATUS_WRITTEN }} · " +
                    "待创建 ${ledger.count { it.status == AlarmLedgerEntity.STATUS_PENDING }}",
                "闹钟台账" to "${ledger.count(isActive)} 条生效中",
            ),
            recentLog = AppGraph.diagnosticsLog.readRecent(),
            crashReports = AppGraph.diagnosticsLog.readCrashReports(),
        )
        return DiagnosticsReport.build(snapshot)
    }

    private fun formatEpoch(raw: String?): String = formatEpoch(raw?.toLongOrNull())

    private fun formatEpoch(epoch: Long?): String =
        epoch?.takeIf { it > 0L }?.let { Dates.formatFullLocalDateTime(it) } ?: "从未"

    private companion object {
        const val UPCOMING_HORIZON_DAYS = 7L
    }
}
