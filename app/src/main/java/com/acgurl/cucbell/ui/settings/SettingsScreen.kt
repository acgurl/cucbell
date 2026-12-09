package com.acgurl.cucbell.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.BuildConfig
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.settings.AlarmMode
import com.acgurl.cucbell.reminder.TodoLiveNotificationManager
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.tabular
import java.util.Locale

private val THRESHOLD_OPTIONS = listOf("08:00", "08:30", "09:00", "09:30", "10:00")
private val LEAD_OPTIONS = listOf(15, 30, 45, 60, 90)
private val WINDOW_OPTIONS = listOf(7, 14)
private val REMINDER_OFFSET_OPTIONS = listOf(48, 24, 12, 1)
private val SYNC_INTERVAL_OPTIONS = listOf(3, 6, 12)
private val COURSE_LEAD_OPTIONS = listOf(5, 10, 15, 20, 30)
private val LOW_BALANCE_OPTIONS = listOf(10, 20, 30, 50)
private val TRAFFIC_PERCENT_OPTIONS = listOf(5, 10, 20, 30)
private val QUIET_START_OPTIONS = listOf(20, 21, 22, 23, 0)
private val QUIET_END_OPTIONS = listOf(6, 7, 8, 9, 10)

/**
 * 设置页（视觉层级重构版）：
 * 外部 BellSectionHeader + 内部细分隔线分组容器 + 整行可点击开关 + 独立底部危险登出区。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onLoggedOut: () -> Unit,
    onOpenReminderCenter: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val updateState by viewModel.update.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        viewModel.refreshPermissionSnapshot(context)
        onPauseOrDispose { }
    }

    LaunchedEffect(state.loggedOut) {
        if (state.loggedOut) onLoggedOut()
    }

    LaunchedEffect(state.message) {
        val msg = state.message
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    val notificationGranted = state.notificationGranted

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
            )
        },
    ) { innerPadding ->
        val settings = state.settings
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. 早八闹钟策略
            item(key = "alarm_section", contentType = "settings_group") {
                Column(
                    modifier = Modifier.bellEntrance(index = 0, key = "settings_alarm"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BellSectionHeader(
                        title = stringResource(R.string.ui_settings_001),
                        accentColor = MaterialTheme.colorScheme.primary,
                    )
                    BellCard {
                        Column(modifier = Modifier.padding(vertical = 8.dp)) {
                            ChipSelectorSetting(
                                title = stringResource(R.string.ui_settings_002),
                                subtitle = stringResource(R.string.ui_settings_003),
                                summary = settings.alarmThresholdTime,
                            ) {
                                for (option in THRESHOLD_OPTIONS) {
                                    FilterChip(
                                        selected = settings.alarmThresholdTime == option,
                                        onClick = { viewModel.setThresholdTime(option) },
                                        label = {
                                            Text(
                                                text = option,
                                                style = MaterialTheme.typography.labelLarge.tabular(),
                                            )
                                        },
                                    )
                                }
                            }

                            SettingDivider()

                            ChipSelectorSetting(
                                title = stringResource(R.string.ui_settings_004),
                                summary = stringResource(R.string.ui_settings_005, settings.alarmLeadMinutes),
                            ) {
                                for (mins in LEAD_OPTIONS) {
                                    FilterChip(
                                        selected = settings.alarmLeadMinutes == mins,
                                        onClick = { viewModel.setLeadMinutes(mins) },
                                        label = {
                                            Text(
                                                text = stringResource(R.string.ui_settings_006, mins),
                                                style = MaterialTheme.typography.labelLarge.tabular(),
                                            )
                                        },
                                    )
                                }
                            }

                            SettingDivider()

                            ChipSelectorSetting(
                                title = stringResource(R.string.ui_settings_007),
                                summary = if (settings.alarmMode == AlarmMode.ROLLING) stringResource(R.string.ui_settings_008) else stringResource(R.string.ui_ledger_019),
                            ) {
                                FilterChip(
                                    selected = settings.alarmMode == AlarmMode.ROLLING,
                                    onClick = { viewModel.setAlarmMode(AlarmMode.ROLLING) },
                                    label = { Text(stringResource(R.string.ui_settings_009)) },
                                )
                                FilterChip(
                                    selected = settings.alarmMode == AlarmMode.WEEKLY,
                                    onClick = { viewModel.setAlarmMode(AlarmMode.WEEKLY) },
                                    label = { Text(stringResource(R.string.ui_settings_010)) },
                                )
                            }

                            if (settings.alarmMode == AlarmMode.ROLLING) {
                                SettingDivider()
                                ChipSelectorSetting(
                                    title = stringResource(R.string.ui_settings_011),
                                    summary = stringResource(R.string.ui_settings_012, settings.alarmWindowDays),
                                ) {
                                    for (days in WINDOW_OPTIONS) {
                                        FilterChip(
                                            selected = settings.alarmWindowDays == days,
                                            onClick = { viewModel.setWindowDays(days) },
                                            label = {
                                                Text(
                                                    text = stringResource(R.string.ui_settings_012, days),
                                                    style = MaterialTheme.typography.labelLarge.tabular(),
                                                )
                                            },
                                        )
                                    }
                                }
                            }

                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .padding(top = 1.dp)
                                            .size(16.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.ui_settings_013),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. 待办与通知提醒
            item(key = "todo_section", contentType = "settings_group") {
                Column(
                    modifier = Modifier.bellEntrance(index = 1, key = "settings_todo"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BellSectionHeader(
                        title = stringResource(R.string.ui_settings_014),
                        accentColor = MaterialTheme.colorScheme.tertiary,
                    )
                    BellCard {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            SwitchSettingRow(
                                icon = Icons.Default.Notifications,
                                title = stringResource(R.string.ui_settings_015),
                                subtitle = if (notificationGranted) {
                                    stringResource(R.string.ui_settings_016)
                                } else {
                                    stringResource(R.string.ui_settings_017)
                                },
                                checked = settings.notificationsEnabled,
                                onCheckedChange = { viewModel.setNotificationsEnabled(it) },
                            )

                            if (!notificationGranted) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.ui_settings_018),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(
                                            onClick = {
                                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                    data = "package:${context.packageName}".toUri()
                                                }
                                                runCatching { context.startActivity(intent) }
                                            },
                                        ) {
                                            Text(stringResource(R.string.ui_settings_019))
                                        }
                                    }
                                }
                            }

                            SettingDivider()

                            val offsetSummary = settings.todoReminderOffsets
                                .sortedDescending()
                                .joinToString(" / ") { "${it}h" }
                                .ifEmpty { stringResource(R.string.ui_settings_020) }
                            ChipSelectorSetting(
                                title = stringResource(R.string.ui_settings_021),
                                summary = offsetSummary,
                            ) {
                                for (hours in REMINDER_OFFSET_OPTIONS) {
                                    FilterChip(
                                        selected = hours in settings.todoReminderOffsets,
                                        onClick = { viewModel.toggleReminderOffset(hours) },
                                        label = {
                                            Text(
                                                text = stringResource(R.string.ui_settings_022, hours),
                                                style = MaterialTheme.typography.labelLarge.tabular(),
                                            )
                                        },
                                    )
                                }
                            }

                            SettingDivider()

                            SwitchSettingRow(
                                icon = Icons.Default.NotificationsActive,
                                title = stringResource(R.string.ui_settings_023),
                                subtitle = when {
                                    !state.liveUpdateSupported -> stringResource(R.string.ui_settings_024)
                                    state.liveUpdatePromotedAllowed -> stringResource(R.string.ui_settings_025)
                                    else -> stringResource(R.string.ui_settings_026)
                                },
                                checked = settings.todoLiveUpdatesEnabled,
                                onCheckedChange = viewModel::setTodoLiveUpdatesEnabled,
                            )

                            if (settings.notificationsEnabled && settings.todoLiveUpdatesEnabled) {
                                FlowRow(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (state.liveUpdateSupported && !state.liveUpdatePromotedAllowed) {
                                        TextButton(
                                            onClick = { TodoLiveNotificationManager.openLiveUpdateSettings(context) },
                                        ) {
                                            Text(stringResource(R.string.ui_settings_027))
                                        }
                                    }
                                    if (state.notificationGranted) {
                                        TextButton(
                                            onClick = { viewModel.sendLiveUpdatePreview(context) },
                                        ) {
                                            Text(stringResource(R.string.ui_settings_028))
                                        }
                                    }
                                }
                            }

                            SettingDivider()

                            SwitchSettingRow(
                                icon = Icons.Default.Alarm,
                                title = stringResource(R.string.ui_settings_029),
                                subtitle = stringResource(R.string.ui_settings_030),
                                checked = settings.todoAlarmGrade,
                                onCheckedChange = { viewModel.setTodoAlarmGrade(it) },
                            )
                        }
                    }
                }
            }

            // 3. 课程实况提醒
            item(key = "course_reminder_section", contentType = "settings_group") {
                Column(
                    modifier = Modifier.bellEntrance(index = 2, key = "settings_course"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BellSectionHeader(
                        title = stringResource(R.string.settings_course_reminder_title),
                        accentColor = MaterialTheme.colorScheme.secondary,
                    )
                    BellCard {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            SwitchSettingRow(
                                icon = Icons.Default.Schedule,
                                title = stringResource(R.string.settings_course_reminder_switch),
                                subtitle = if (settings.courseReminderEnabled) {
                                    stringResource(
                                        R.string.settings_course_reminder_subtitle,
                                        settings.courseReminderLeadMinutes,
                                    )
                                } else {
                                    stringResource(R.string.settings_course_reminder_off_subtitle)
                                },
                                checked = settings.courseReminderEnabled,
                                onCheckedChange = viewModel::setCourseReminderEnabled,
                            )
                            if (settings.courseReminderEnabled) {
                                SettingDivider()
                                ChipSelectorSetting(
                                    title = stringResource(R.string.settings_course_reminder_lead_title),
                                    summary = stringResource(
                                        R.string.settings_course_reminder_lead_summary,
                                        settings.courseReminderLeadMinutes,
                                    ),
                                ) {
                                    for (minutes in COURSE_LEAD_OPTIONS) {
                                        FilterChip(
                                            selected = settings.courseReminderLeadMinutes == minutes,
                                            onClick = { viewModel.setCourseReminderLeadMinutes(minutes) },
                                            label = {
                                                Text(
                                                    text = stringResource(
                                                        R.string.settings_course_reminder_lead_option,
                                                        minutes,
                                                    ),
                                                    style = MaterialTheme.typography.labelLarge.tabular(),
                                                )
                                            },
                                        )
                                    }
                                }
                                if (notificationGranted) {
                                    TextButton(onClick = { viewModel.sendCourseLivePreview(context) }) {
                                        Text(stringResource(R.string.settings_course_reminder_preview))
                                    }
                                }
                                if (state.liveUpdateSupported && !state.liveUpdatePromotedAllowed) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.settings_course_reminder_promotion_hint),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(
                                            onClick = {
                                                TodoLiveNotificationManager.openLiveUpdateSettings(context)
                                            },
                                        ) {
                                            Text(stringResource(R.string.ui_settings_027))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. 提醒与自检入口：即将提醒、准时率、后台限制与诊断导出
            item(key = "reminder_center_entry", contentType = "settings_entry") {
                BellCard(
                    onClick = onOpenReminderCenter,
                    modifier = Modifier.bellEntrance(index = 3, key = "settings_reminder_center"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.reminder_center_entry_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = stringResource(R.string.reminder_center_entry_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.reminder_center_title),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 5. 校园提醒
            item(key = "campus_reminder_section", contentType = "settings_group") {
                Column(
                    modifier = Modifier.bellEntrance(index = 4, key = "settings_campus_reminders"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BellSectionHeader(
                        title = stringResource(R.string.settings_campus_reminders_title),
                        accentColor = MaterialTheme.colorScheme.secondary,
                    )
                    BellCard {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            SwitchSettingRow(
                                icon = Icons.AutoMirrored.Filled.EventNote,
                                title = stringResource(R.string.settings_timetable_change_title),
                                subtitle = stringResource(R.string.settings_timetable_change_subtitle),
                                checked = settings.timetableChangeEnabled,
                                onCheckedChange = viewModel::setTimetableChangeEnabled,
                            )
                            SettingDivider()
                            SwitchSettingRow(
                                icon = Icons.Default.Alarm,
                                title = stringResource(R.string.settings_exam_reminder_title),
                                subtitle = stringResource(R.string.settings_exam_reminder_subtitle),
                                checked = settings.examRemindersEnabled,
                                onCheckedChange = viewModel::setExamRemindersEnabled,
                            )
                            SettingDivider()
                            SwitchSettingRow(
                                icon = Icons.AutoMirrored.Filled.MenuBook,
                                title = stringResource(R.string.settings_library_reminder_title),
                                subtitle = stringResource(R.string.settings_library_reminder_subtitle),
                                checked = settings.libraryDueRemindersEnabled,
                                onCheckedChange = viewModel::setLibraryDueRemindersEnabled,
                            )
                            SettingDivider()
                            SwitchSettingRow(
                                icon = Icons.Default.Campaign,
                                title = stringResource(R.string.settings_campus_notices_title),
                                subtitle = stringResource(R.string.settings_campus_notices_subtitle),
                                checked = settings.campusNoticesEnabled,
                                onCheckedChange = viewModel::setCampusNoticesEnabled,
                            )
                            SettingDivider()
                            SwitchSettingRow(
                                icon = Icons.Default.CreditCard,
                                title = stringResource(R.string.settings_card_balance_title),
                                subtitle = stringResource(
                                    R.string.settings_card_balance_subtitle,
                                    settings.cardLowBalanceYuan,
                                ),
                                checked = settings.cardLowBalanceEnabled,
                                onCheckedChange = viewModel::setCardLowBalanceEnabled,
                            )
                            if (settings.cardLowBalanceEnabled) {
                                SettingDivider()
                                ChipSelectorSetting(
                                    title = stringResource(R.string.settings_card_threshold_title),
                                    summary = stringResource(
                                        R.string.settings_card_threshold_summary,
                                        settings.cardLowBalanceYuan,
                                    ),
                                ) {
                                    for (yuan in LOW_BALANCE_OPTIONS) {
                                        FilterChip(
                                            selected = settings.cardLowBalanceYuan == yuan,
                                            onClick = { viewModel.setCardLowBalanceYuan(yuan) },
                                            label = {
                                                Text(
                                                    text = stringResource(
                                                        R.string.settings_card_threshold_option,
                                                        yuan,
                                                    ),
                                                    style = MaterialTheme.typography.labelLarge.tabular(),
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                            SettingDivider()
                            SwitchSettingRow(
                                icon = Icons.Default.Wifi,
                                title = stringResource(R.string.settings_inet_traffic_title),
                                subtitle = stringResource(
                                    R.string.settings_inet_traffic_subtitle,
                                    settings.inetTrafficAlertPercent,
                                ),
                                checked = settings.inetTrafficAlertEnabled,
                                onCheckedChange = viewModel::setInetTrafficAlertEnabled,
                            )
                            if (settings.inetTrafficAlertEnabled) {
                                SettingDivider()
                                ChipSelectorSetting(
                                    title = stringResource(R.string.settings_inet_threshold_title),
                                    summary = stringResource(
                                        R.string.settings_inet_threshold_summary,
                                        settings.inetTrafficAlertPercent,
                                    ),
                                ) {
                                    for (percent in TRAFFIC_PERCENT_OPTIONS) {
                                        FilterChip(
                                            selected = settings.inetTrafficAlertPercent == percent,
                                            onClick = { viewModel.setInetTrafficAlertPercent(percent) },
                                            label = {
                                                Text(
                                                    text = stringResource(
                                                        R.string.settings_inet_threshold_option,
                                                        percent,
                                                    ),
                                                    style = MaterialTheme.typography.labelLarge.tabular(),
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                            SettingDivider()
                            SwitchSettingRow(
                                icon = Icons.Default.Bedtime,
                                title = stringResource(R.string.settings_quiet_hours_title),
                                subtitle = stringResource(
                                    R.string.settings_quiet_hours_subtitle,
                                    settings.quietHoursStart,
                                    settings.quietHoursEnd,
                                ),
                                checked = settings.quietHoursEnabled,
                                onCheckedChange = viewModel::setQuietHoursEnabled,
                            )
                            if (settings.quietHoursEnabled) {
                                SettingDivider()
                                ChipSelectorSetting(
                                    title = stringResource(R.string.settings_quiet_range_title),
                                    summary = stringResource(
                                        R.string.settings_quiet_range_summary,
                                        settings.quietHoursStart,
                                        settings.quietHoursEnd,
                                    ),
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        QuietHourChips(
                                            label = stringResource(R.string.settings_quiet_start_label),
                                            options = QUIET_START_OPTIONS,
                                            selected = settings.quietHoursStart,
                                            onSelect = { hour ->
                                                viewModel.setQuietHours(hour, settings.quietHoursEnd)
                                            },
                                        )
                                        QuietHourChips(
                                            label = stringResource(R.string.settings_quiet_end_label),
                                            options = QUIET_END_OPTIONS,
                                            selected = settings.quietHoursEnd,
                                            onSelect = { hour ->
                                                viewModel.setQuietHours(settings.quietHoursStart, hour)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 6. 同步与外观
            item(key = "sync_appearance_section", contentType = "settings_group") {
                Column(
                    modifier = Modifier.bellEntrance(index = 5, key = "settings_sync"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BellSectionHeader(title = stringResource(R.string.ui_settings_031))
                    BellCard {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            ChipSelectorSetting(
                                title = stringResource(R.string.ui_settings_032),
                                summary = stringResource(R.string.ui_settings_033, settings.syncIntervalHours),
                            ) {
                                for (hours in SYNC_INTERVAL_OPTIONS) {
                                    FilterChip(
                                        selected = settings.syncIntervalHours == hours,
                                        onClick = { viewModel.setSyncIntervalHours(hours) },
                                        label = {
                                            Text(
                                                text = stringResource(R.string.ui_settings_033, hours),
                                                style = MaterialTheme.typography.labelLarge.tabular(),
                                            )
                                        },
                                    )
                                }
                            }

                            SettingDivider()

                            SwitchSettingRow(
                                icon = Icons.Default.Sync,
                                title = stringResource(R.string.settings_sync_wifi_only_title),
                                subtitle = stringResource(R.string.settings_sync_wifi_only_subtitle),
                                checked = settings.syncWifiOnly,
                                onCheckedChange = viewModel::setSyncWifiOnly,
                            )

                            SettingDivider()

                            SwitchSettingRow(
                                icon = Icons.Default.Palette,
                                title = stringResource(R.string.ui_settings_034),
                                subtitle = stringResource(R.string.ui_settings_035),
                                checked = settings.dynamicColor,
                                onCheckedChange = viewModel::setDynamicColor,
                            )
                        }
                    }
                }
            }

            // 7. 隐私与关于
            item(key = "privacy_about_section", contentType = "settings_group") {
                Column(
                    modifier = Modifier.bellEntrance(index = 6, key = "settings_privacy"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BellSectionHeader(title = stringResource(R.string.ui_settings_036))
                    BellCard {
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 56.dp)
                                    .clickable { showPrivacyDialog = true }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PrivacyTip,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_privacy_title),
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    Text(
                                        text = stringResource(R.string.ui_settings_037),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.todo_live_action_open),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            SettingDivider()

                            val checking = updateState is UpdateUiState.Checking
                            val downloading = updateState is UpdateUiState.Downloading
                            val updateSubtitle = when (val value = updateState) {
                                UpdateUiState.Checking ->
                                    stringResource(R.string.settings_check_update_checking)
                                is UpdateUiState.Downloading -> {
                                    val percent = if (value.totalBytes > 0L) {
                                        ((value.downloadedBytes * 100) / value.totalBytes).toInt()
                                    } else {
                                        0
                                    }
                                    stringResource(R.string.settings_check_update_downloading, percent)
                                }
                                is UpdateUiState.Available -> stringResource(
                                    R.string.settings_check_update_available,
                                    value.release.version,
                                )
                                is UpdateUiState.Ready -> stringResource(
                                    R.string.settings_check_update_ready,
                                    value.release.version,
                                )
                                is UpdateUiState.Failed -> value.release?.let {
                                    stringResource(R.string.settings_check_update_available, it.version)
                                } ?: stringResource(R.string.settings_check_update_subtitle)
                                UpdateUiState.Idle ->
                                    stringResource(R.string.settings_check_update_subtitle)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 56.dp)
                                    .clickable(enabled = !checking && !downloading) {
                                        viewModel.checkForUpdate()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SystemUpdate,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_check_update),
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    Text(
                                        text = updateSubtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (checking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            SettingDivider()

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 52.dp)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = stringResource(R.string.ui_settings_038),
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.bodyMedium.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // 5. 独立底部危险登出操作
            item(key = "logout_section", contentType = "logout") {
                OutlinedButton(
                    onClick = { showLogoutDialog = true },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .bellEntrance(index = 7, key = "settings_logout"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Logout,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_logout),
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text(stringResource(R.string.settings_privacy_title)) },
            text = {
                Text(
                    stringResource(R.string.ui_settings_039) +
                        stringResource(R.string.ui_settings_040) +
                        stringResource(R.string.ui_settings_041),
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) {
                    Text(stringResource(R.string.ui_settings_042))
                }
            },
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text(stringResource(R.string.settings_logout)) },
            text = { Text(stringResource(R.string.ui_settings_043)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutDialog = false
                        viewModel.logout(context)
                    },
                ) {
                    Text(stringResource(R.string.ui_settings_044), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text(stringResource(R.string.ui_inet_036))
                }
            },
        )
    }

    val dialogState = updateState
    if (dialogState is UpdateUiState.Available ||
        dialogState is UpdateUiState.Downloading ||
        dialogState is UpdateUiState.Ready ||
        (dialogState is UpdateUiState.Failed && dialogState.release != null)
    ) {
        UpdateAvailableDialog(
            state = dialogState,
            onDownload = viewModel::downloadUpdate,
            onInstall = viewModel::installUpdate,
            onDismiss = viewModel::dismissUpdate,
            onGrantPermission = { viewModel.requestInstallPermission(context) },
            onOpenReleasePage = { url ->
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, url.toUri())
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        )
    }
}

@Composable
private fun UpdateAvailableDialog(
    state: UpdateUiState,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
    onGrantPermission: () -> Unit,
    onOpenReleasePage: (String) -> Unit,
) {
    val release = when (state) {
        is UpdateUiState.Available -> state.release
        is UpdateUiState.Downloading -> state.release
        is UpdateUiState.Ready -> state.release
        is UpdateUiState.Failed -> state.release ?: return
        else -> return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(
                        R.string.update_dialog_version,
                        BuildConfig.VERSION_NAME,
                        release.version,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = buildString {
                        append(
                            stringResource(
                                R.string.update_dialog_size,
                                formatByteSize(release.apkSize),
                            ),
                        )
                        val published = release.publishedAt?.substringBefore('T')
                        if (!published.isNullOrBlank()) {
                            append("  ·  ")
                            append(stringResource(R.string.update_dialog_published, published))
                        }
                    },
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
                Text(
                    text = release.notes.trim()
                        .ifBlank { stringResource(R.string.update_dialog_notes_empty) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState()),
                )
                when (state) {
                    is UpdateUiState.Downloading -> {
                        val fraction = if (state.totalBytes > 0L) {
                            (state.downloadedBytes.toFloat() / state.totalBytes)
                                .coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp)),
                        )
                        Text(
                            text = if (state.totalBytes > 0L) {
                                stringResource(
                                    R.string.update_download_progress,
                                    (fraction * 100).toInt(),
                                    formatByteSize(state.downloadedBytes),
                                    formatByteSize(state.totalBytes),
                                )
                            } else {
                                stringResource(R.string.update_download_preparing)
                            },
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is UpdateUiState.Ready -> {
                        if (state.needsPermission) {
                            UpdatePermissionNotice(onGrantPermission)
                        }
                    }
                    is UpdateUiState.Failed -> {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    else -> Unit
                }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateUiState.Available -> {
                    TextButton(onClick = onDownload) {
                        Text(stringResource(R.string.update_action_download))
                    }
                }
                is UpdateUiState.Ready -> {
                    if (!state.needsPermission) {
                        TextButton(onClick = onInstall) {
                            Text(stringResource(R.string.update_action_install))
                        }
                    }
                }
                is UpdateUiState.Failed -> {
                    TextButton(onClick = onDownload) {
                        Text(stringResource(R.string.update_action_retry))
                    }
                }
                else -> Unit
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (release.pageUrl.isNotBlank()) {
                    TextButton(onClick = { onOpenReleasePage(release.pageUrl) }) {
                        Text(stringResource(R.string.update_action_release_page))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(
                        stringResource(
                            if (state is UpdateUiState.Downloading) {
                                R.string.ui_inet_036
                            } else {
                                R.string.update_action_later
                            },
                        ),
                    )
                }
            }
        },
    )
}

@Composable
private fun UpdatePermissionNotice(onGrant: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.update_install_needs_permission),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onGrant) {
                Text(stringResource(R.string.update_action_grant_install))
            }
        }
    }
}

private fun formatByteSize(bytes: Long): String = when {
    bytes >= 1_000_000_000L ->
        String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0)
    bytes >= 1_000_000L ->
        String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
    bytes >= 1_000L ->
        String.format(Locale.US, "%.0f KB", bytes / 1_000.0)
    else -> "$bytes B"
}

/**
 * 免打扰起止各一行候选：前面一个小标签（开始 / 结束），后面是整点候选。
 */
@Composable
private fun QuietHourChips(
    label: String,
    options: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(32.dp),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (hour in options) {
                FilterChip(
                    selected = selected == hour,
                    onClick = { onSelect(hour) },
                    label = {
                        Text(
                            text = stringResource(R.string.settings_quiet_hour_option, hour),
                            style = MaterialTheme.typography.labelLarge.tabular(),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun SettingDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipSelectorSetting(
    title: String,
    summary: String,
    subtitle: String? = null,
    chips: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            BellPill(
                text = summary,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            chips()
        }
    }
}

@Composable
private fun SwitchSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
