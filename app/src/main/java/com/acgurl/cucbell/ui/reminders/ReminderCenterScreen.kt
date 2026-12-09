package com.acgurl.cucbell.ui.reminders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.reminder.ReminderHealth
import com.acgurl.cucbell.reminder.ReminderHealthAction
import com.acgurl.cucbell.reminder.ReminderHealthLevel
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellDetailTopBar
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.BellStatusBanner
import com.acgurl.cucbell.ui.components.bellEntrance

/**
 * 提醒与自检页：提醒链路自检 → 投递准时率 → 即将提醒 → 闹钟台账入口 → 诊断导出。
 * 二级页，从设置页与首页「后台未运行」横幅进入。
 */
@Composable
fun ReminderCenterScreen(
    onBack: () -> Unit,
    onOpenLedger: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReminderCenterViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // 从系统设置页返回后权限、电池状态可能变了，每次回到前台都重算一遍
    LifecycleResumeEffect(Unit) {
        viewModel.refreshHealth(context)
        onPauseOrDispose { }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            BellDetailTopBar(
                title = stringResource(R.string.reminder_center_title),
                onBack = onBack,
                subtitle = stringResource(R.string.reminder_center_subtitle),
                actions = {
                    IconButton(onClick = { viewModel.refreshHealth(context) }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.reminder_center_refresh),
                        )
                    }
                    IconButton(
                        enabled = !state.syncing,
                        onClick = { viewModel.syncNow(context) },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = stringResource(R.string.reminder_health_action_sync),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!state.message.isNullOrBlank()) {
                item(key = "status", contentType = "status") {
                    BellStatusBanner(
                        message = state.message.orEmpty(),
                        onDismiss = viewModel::clearMessage,
                    )
                }
            }

            item(key = "health", contentType = "health") {
                HealthCard(
                    state = state,
                    onAction = { action ->
                        when (action) {
                            ReminderHealthAction.NOTIFICATION_SETTINGS ->
                                viewModel.openNotificationSettings(context)
                            ReminderHealthAction.LIVE_UPDATE_SETTINGS ->
                                com.acgurl.cucbell.reminder.TodoLiveNotificationManager
                                    .openLiveUpdateSettings(context)
                            ReminderHealthAction.BATTERY_SETTINGS ->
                                viewModel.openBatterySettings(context)
                            ReminderHealthAction.SYNC_NOW -> viewModel.syncNow(context)
                            ReminderHealthAction.NONE -> Unit
                        }
                    },
                    onOpenBatteryList = { viewModel.openBatteryOptimizationList(context) },
                    modifier = Modifier.bellEntrance(index = 0, key = "reminder_health"),
                )
            }

            item(key = "latency", contentType = "latency") {
                LatencyCard(
                    state = state,
                    modifier = Modifier.bellEntrance(index = 1, key = "reminder_latency"),
                )
            }

            item(key = "upcoming", contentType = "upcoming") {
                Column(
                    modifier = Modifier.bellEntrance(index = 2, key = "reminder_upcoming"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BellSectionHeader(
                        title = stringResource(R.string.reminder_upcoming_title),
                        count = state.upcoming.size.takeIf { it > 0 },
                        accentColor = MaterialTheme.colorScheme.primary,
                    )
                    BellCard {
                        if (state.upcoming.isEmpty()) {
                            BellEmptyState(
                                icon = Icons.Default.NotificationsNone,
                                title = stringResource(R.string.reminder_upcoming_empty),
                                subtitle = stringResource(R.string.reminder_upcoming_empty_hint),
                            )
                        } else {
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                state.upcoming.forEachIndexed { index, reminder ->
                                    UpcomingReminderRow(reminder = reminder)
                                    if (index < state.upcoming.lastIndex) {
                                        ReminderDivider()
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "ledger_entry", contentType = "entry") {
                BellCard(
                    onClick = onOpenLedger,
                    modifier = Modifier.bellEntrance(index = 3, key = "reminder_ledger_entry"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Alarm,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.reminder_ledger_entry_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = stringResource(R.string.reminder_ledger_entry_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.ledger_title),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "diagnostics", contentType = "diagnostics") {
                DiagnosticsCard(
                    exporting = state.exporting,
                    onExport = {
                        viewModel.exportDiagnostics { file ->
                            com.acgurl.cucbell.util.DiagnosticsExporter.share(context, file)
                        }
                    },
                    modifier = Modifier.bellEntrance(index = 4, key = "reminder_diagnostics"),
                )
            }
        }
    }
}

@Composable
internal fun ReminderDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
    )
}

/** 距离某个时刻过去了多少个整小时；时刻无效返回 0，有值时至少返回 1。 */
internal fun hoursSince(epoch: Long, nowEpoch: Long = System.currentTimeMillis()): Int {
    if (epoch <= 0L) return 0
    return ((nowEpoch - epoch) / MILLIS_PER_HOUR).coerceAtLeast(1L).toInt()
}

private const val MILLIS_PER_HOUR = 60L * 60L * 1000L
