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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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

private val THRESHOLD_OPTIONS = listOf("08:00", "08:30", "09:00", "09:30", "10:00")
private val LEAD_OPTIONS = listOf(15, 30, 45, 60, 90)
private val WINDOW_OPTIONS = listOf(7, 14)
private val REMINDER_OFFSET_OPTIONS = listOf(48, 24, 12, 1)
private val SYNC_INTERVAL_OPTIONS = listOf(3, 6, 12)

/**
 * 设置页（视觉层级重构版）：
 * 外部 BellSectionHeader + 内部细分隔线分组容器 + 整行可点击开关 + 独立底部危险登出区。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onLoggedOut: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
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

            // 3. 同步与外观
            item(key = "sync_appearance_section", contentType = "settings_group") {
                Column(
                    modifier = Modifier.bellEntrance(index = 2, key = "settings_sync"),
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

            // 4. 隐私与关于
            item(key = "privacy_about_section", contentType = "settings_group") {
                Column(
                    modifier = Modifier.bellEntrance(index = 3, key = "settings_privacy"),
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
                        .bellEntrance(index = 4, key = "settings_logout"),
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
