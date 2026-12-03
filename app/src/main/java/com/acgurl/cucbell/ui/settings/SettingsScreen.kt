package com.acgurl.cucbell.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.BuildConfig
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.settings.AlarmMode
import com.acgurl.cucbell.reminder.TodoLiveNotificationManager

private val THRESHOLD_OPTIONS = listOf("08:00", "08:30", "09:00", "09:30", "10:00")
private val LEAD_OPTIONS = listOf(15, 30, 45, 60, 90)
private val WINDOW_OPTIONS = listOf(7, 14)
private val REMINDER_OFFSET_OPTIONS = listOf(48, 24, 12, 1)
private val SYNC_INTERVAL_OPTIONS = listOf(3, 6, 12)

/**
 * 设置页（设计 §7.2 / §8.1 / §9.2 / M5）：完整呈现全部 10 项设置、隐私声明与登出清理。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onLoggedOut: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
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
                title = { Text(text = stringResource(R.string.settings_title)) },
            )
        },
    ) { innerPadding ->
        val settings = state.settings
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "alarm_section", contentType = "settings_card") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("早八闹钟策略", style = MaterialTheme.typography.titleMedium)

                        Text("早八判定阈值（首节课开始 ≤ 该时间）", style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (option in THRESHOLD_OPTIONS) {
                                FilterChip(
                                    selected = settings.alarmThresholdTime == option,
                                    onClick = { viewModel.setThresholdTime(option) },
                                    label = { Text(option) },
                                )
                            }
                        }

                        Text("闹钟提前量（分钟）", style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (mins in LEAD_OPTIONS) {
                                FilterChip(
                                    selected = settings.alarmLeadMinutes == mins,
                                    onClick = { viewModel.setLeadMinutes(mins) },
                                    label = { Text("${mins}分") },
                                )
                            }
                        }

                        Text("闹钟模式", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            Text("滚动写入窗口", style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (days in WINDOW_OPTIONS) {
                                    FilterChip(
                                        selected = settings.alarmWindowDays == days,
                                        onClick = { viewModel.setWindowDays(days) },
                                        label = { Text("未来 ${days} 天") },
                                    )
                                }
                            }
                        }

                        Text(
                            text = "修改策略后仅更新待建计划，需在首页或闹钟台账中主动点击创建才会写入系统时钟。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "todo_section", contentType = "settings_card") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("待办与通知提醒", style = MaterialTheme.typography.titleMedium)

                        SwitchSettingRow(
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
                            TextButton(
                                onClick = {
                                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                        data = "package:${context.packageName}".toUri()
                                    }
                                    runCatching { context.startActivity(intent) }
                                },
                            ) {
                                Text("打开系统应用权限设置")
                            }
                        }

                        Text("提前提醒档位（可多选）", style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (hours in REMINDER_OFFSET_OPTIONS) {
                                FilterChip(
                                    selected = hours in settings.todoReminderOffsets,
                                    onClick = { viewModel.toggleReminderOffset(hours) },
                                    label = { Text("提前 ${hours}h") },
                                )
                            }
                        }

                        SwitchSettingRow(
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
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

                        SwitchSettingRow(
                            title = "重要待办闹钟级提醒",
                            subtitle = "在待办页标星「重要」后，截止前 1 小时额外写入系统时钟闹钟",
                            checked = settings.todoAlarmGrade,
                            onCheckedChange = { viewModel.setTodoAlarmGrade(it) },
                        )
                    }
                }
            }

            item(key = "sync_appearance_section", contentType = "settings_card") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("同步与外观", style = MaterialTheme.typography.titleMedium)

                        Text("后台自动同步频率", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (hours in SYNC_INTERVAL_OPTIONS) {
                                FilterChip(
                                    selected = settings.syncIntervalHours == hours,
                                    onClick = { viewModel.setSyncIntervalHours(hours) },
                                    label = { Text("每 ${hours} 小时") },
                                )
                            }
                        }

                        SwitchSettingRow(
                            title = "Material You 动态取色",
                            subtitle = "跟随系统壁纸主题色板",
                            checked = settings.dynamicColor,
                            onCheckedChange = viewModel::setDynamicColor,
                        )
                    }
                }
            }

            item(key = "privacy_logout_section", contentType = "settings_card") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_privacy_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "本应用直连中国传媒大学官方接口（*.cuc.edu.cn），不保存账号密码，无任何第三方数据收集或中转。当前版本 v${BuildConfig.VERSION_NAME}。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { showPrivacyDialog = true }) {
                            Text("查看完整隐私与权限声明")
                        }
                        OutlinedButton(
                            onClick = { showLogoutDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Text(stringResource(R.string.settings_logout))
                        }
                    }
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
                    "1. 不保存账号密码：仅在应用私有沙箱内保存统一认证与教务/畅课会话 Cookie，卸载即清除。\n" +
                        "2. 纯本地直连与只读：所有请求由手机直发 *.cuc.edu.cn，仅执行只读查询，无任何第三方服务器。\n" +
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
            text = { Text("将清除本地会话 Cookie、离线课表/待办缓存，取消后台提醒任务，并尝试清理全部 [CUC] 系统闹钟。确定继续吗？") },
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
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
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
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
