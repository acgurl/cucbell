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
                        title = "早八闹钟策略",
                        accentColor = MaterialTheme.colorScheme.primary,
                    )
                    BellCard {
                        Column(modifier = Modifier.padding(vertical = 8.dp)) {
                            ChipSelectorSetting(
                                title = "早八判定阈值",
                                subtitle = "首节课开始时间不晚于该时间即触发",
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
                                title = "闹钟提前量",
                                summary = "${settings.alarmLeadMinutes} 分钟",
                            ) {
                                for (mins in LEAD_OPTIONS) {
                                    FilterChip(
                                        selected = settings.alarmLeadMinutes == mins,
                                        onClick = { viewModel.setLeadMinutes(mins) },
                                        label = {
                                            Text(
                                                text = "${mins}分",
                                                style = MaterialTheme.typography.labelLarge.tabular(),
                                            )
                                        },
                                    )
                                }
                            }

                            SettingDivider()

                            ChipSelectorSetting(
                                title = "闹钟写入模式",
                                summary = if (settings.alarmMode == AlarmMode.ROLLING) "滚动一次性" else "每周循环",
                            ) {
                                FilterChip(
                                    selected = settings.alarmMode == AlarmMode.ROLLING,
                                    onClick = { viewModel.setAlarmMode(AlarmMode.ROLLING) },
                                    label = { Text("滚动一次性（推荐）") },
                                )
                                FilterChip(
                                    selected = settings.alarmMode == AlarmMode.WEEKLY,
                                    onClick = { viewModel.setAlarmMode(AlarmMode.WEEKLY) },
                                    label = { Text("每周循环（极简）") },
                                )
                            }

                            if (settings.alarmMode == AlarmMode.ROLLING) {
                                SettingDivider()
                                ChipSelectorSetting(
                                    title = "滚动写入窗口",
                                    summary = "未来 ${settings.alarmWindowDays} 天",
                                ) {
                                    for (days in WINDOW_OPTIONS) {
                                        FilterChip(
                                            selected = settings.alarmWindowDays == days,
                                            onClick = { viewModel.setWindowDays(days) },
                                            label = {
                                                Text(
                                                    text = "未来 $days 天",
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
                                        text = "修改策略后仅更新待建计划，需在首页或闹钟台账中主动点击创建才会写入系统时钟。",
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
                        title = "待办与通知提醒",
                        accentColor = MaterialTheme.colorScheme.tertiary,
                    )
                    BellCard {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            SwitchSettingRow(
                                icon = Icons.Default.Notifications,
                                title = "启用待办通知提醒",
                                subtitle = if (notificationGranted) {
                                    "系统通知权限已授予"
                                } else {
                                    "尚未授予通知权限，请前往系统设置开启"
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
                                            text = "缺少系统通知权限",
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
                                            Text("前往开启")
                                        }
                                    }
                                }
                            }

                            SettingDivider()

                            val offsetSummary = settings.todoReminderOffsets
                                .sortedDescending()
                                .joinToString(" / ") { "${it}h" }
                                .ifEmpty { "未选择" }
                            ChipSelectorSetting(
                                title = "提前提醒档位（可多选）",
                                summary = offsetSummary,
                            ) {
                                for (hours in REMINDER_OFFSET_OPTIONS) {
                                    FilterChip(
                                        selected = hours in settings.todoReminderOffsets,
                                        onClick = { viewModel.toggleReminderOffset(hours) },
                                        label = {
                                            Text(
                                                text = "提前 ${hours}h",
                                                style = MaterialTheme.typography.labelLarge.tabular(),
                                            )
                                        },
                                    )
                                }
                            }

                            SettingDivider()

                            SwitchSettingRow(
                                icon = Icons.Default.NotificationsActive,
                                title = "灵动岛 / 实况小窗弹出",
                                subtitle = when {
                                    !state.liveUpdateSupported -> "Android 15 设备将以高优先级浮动通知弹出"
                                    state.liveUpdatePromotedAllowed -> "已获系统实况通知授权，将以原生灵动岛/实况胶囊弹出"
                                    else -> "Android 16+ 支持状态栏胶囊与锁屏实况卡片（建议开启系统实况通知权限）"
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
                                            Text("开启系统实况通知权限")
                                        }
                                    }
                                    if (state.notificationGranted) {
                                        TextButton(
                                            onClick = { viewModel.sendLiveUpdatePreview(context) },
                                        ) {
                                            Text("测试实况小窗弹出")
                                        }
                                    }
                                }
                            }

                            SettingDivider()

                            SwitchSettingRow(
                                icon = Icons.Default.Alarm,
                                title = "重要待办闹钟级提醒",
                                subtitle = "在待办页标星「重要」后，截止前 1 小时额外写入系统时钟闹钟",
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
                    BellSectionHeader(title = "同步与外观")
                    BellCard {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            ChipSelectorSetting(
                                title = "后台自动同步频率",
                                summary = "每 ${settings.syncIntervalHours} 小时",
                            ) {
                                for (hours in SYNC_INTERVAL_OPTIONS) {
                                    FilterChip(
                                        selected = settings.syncIntervalHours == hours,
                                        onClick = { viewModel.setSyncIntervalHours(hours) },
                                        label = {
                                            Text(
                                                text = "每 $hours 小时",
                                                style = MaterialTheme.typography.labelLarge.tabular(),
                                            )
                                        },
                                    )
                                }
                            }

                            SettingDivider()

                            SwitchSettingRow(
                                icon = Icons.Default.Palette,
                                title = "Material You 动态取色",
                                subtitle = "跟随系统壁纸主题色板",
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
                    BellSectionHeader(title = "隐私与关于")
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
                                        text = "直连 *.cuc.edu.cn，校园网密码可选硬件加密保存",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "查看详情",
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
                                    text = "当前版本",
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
                    "1. 凭据与会话安全：统一认证不保存密码，仅在应用私有沙箱内保存会话 Cookie；校园网自助平台仅在您开启「记住密码」时使用 Android Keystore 硬件加密保存于本机，退出校园网、退出登录或卸载即彻底清除。\n\n" +
                        "2. 纯本地直连与只读：所有请求由手机直发 *.cuc.edu.cn，仅执行只读查询，无任何第三方服务器。\n\n" +
                        "3. 最小权限原则：仅使用网络（INTERNET）、通知（POST_NOTIFICATIONS / POST_PROMOTED_NOTIFICATIONS）与系统闹钟（SET_ALARM），闹钟仅在您主动点击创建时写入系统时钟。",
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) {
                    Text("关闭")
                }
            },
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text("退出登录") },
            text = { Text("将清除本地会话 Cookie、加密保存的校园网密码、离线课表/待办缓存，取消后台提醒任务，并尝试清理全部 [CUC] 系统闹钟。确定继续吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutDialog = false
                        viewModel.logout(context)
                    },
                ) {
                    Text("确认退出", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text("取消")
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
