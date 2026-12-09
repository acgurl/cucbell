package com.acgurl.cucbell.ui.reminders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.acgurl.cucbell.R
import com.acgurl.cucbell.reminder.ReminderHealth
import com.acgurl.cucbell.reminder.ReminderHealthAction
import com.acgurl.cucbell.reminder.ReminderHealthCode
import com.acgurl.cucbell.reminder.ReminderHealthIssue
import com.acgurl.cucbell.reminder.ReminderHealthLevel
import com.acgurl.cucbell.reminder.UpcomingReminder
import com.acgurl.cucbell.reminder.UpcomingReminderKind
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.util.Dates

/**
 * 提醒链路自检卡：把「提醒为什么可能收不到」列成一项项可处理的检查。
 */
@Composable
internal fun HealthCard(
    state: ReminderCenterViewModel.UiState,
    onAction: (ReminderHealthAction) -> Unit,
    onOpenBatteryList: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val level = ReminderHealth.overall(state.issues)
    val accent = when (level) {
        ReminderHealthLevel.OK -> MaterialTheme.colorScheme.primary
        ReminderHealthLevel.WARN -> MaterialTheme.colorScheme.tertiary
        ReminderHealthLevel.ERROR -> MaterialTheme.colorScheme.error
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BellSectionHeader(
            title = stringResource(R.string.reminder_health_title),
            accentColor = accent,
        )
        BellCard {
            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                if (state.issues.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.reminder_health_ok),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = stringResource(R.string.reminder_health_ok_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                state.issues.forEachIndexed { index, issue ->
                    HealthIssueRow(
                        issue = issue,
                        staleHours = hoursSince(state.lastBackgroundSyncAt),
                        onAction = onAction,
                        onOpenBatteryList = onOpenBatteryList,
                    )
                    if (index < state.issues.lastIndex) ReminderDivider()
                }
                if (state.syncing) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HealthIssueRow(
    issue: ReminderHealthIssue,
    staleHours: Int,
    onAction: (ReminderHealthAction) -> Unit,
    onOpenBatteryList: () -> Unit,
) {
    val title: String
    val body: String
    when (issue.code) {
        ReminderHealthCode.NOTIFICATION_PERMISSION_MISSING -> {
            title = stringResource(R.string.reminder_health_permission_title)
            body = stringResource(R.string.reminder_health_permission_body)
        }
        ReminderHealthCode.NOTIFICATIONS_DISABLED -> {
            title = stringResource(R.string.reminder_health_disabled_title)
            body = stringResource(R.string.reminder_health_disabled_body)
        }
        ReminderHealthCode.LIVE_UPDATES_NOT_ALLOWED -> {
            title = stringResource(R.string.reminder_health_live_title)
            body = stringResource(R.string.reminder_health_live_body)
        }
        ReminderHealthCode.BATTERY_RESTRICTED -> {
            title = stringResource(R.string.reminder_health_battery_title)
            body = stringResource(R.string.reminder_health_battery_body)
        }
        ReminderHealthCode.BACKGROUND_STALE -> {
            title = stringResource(R.string.reminder_health_stale_title, staleHours)
            body = stringResource(R.string.reminder_health_stale_body)
        }
        ReminderHealthCode.BACKGROUND_NOT_OBSERVED -> {
            title = stringResource(R.string.reminder_health_stale_never_title)
            body = stringResource(R.string.reminder_health_stale_never_body)
        }
    }
    val isError = issue.level == ReminderHealthLevel.ERROR
    val tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
    val icon: ImageVector = if (isError) Icons.Default.ErrorOutline else Icons.Default.Warning

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when (issue.action) {
            ReminderHealthAction.BATTERY_SETTINGS -> Row {
                TextButton(onClick = onOpenBatteryList) {
                    Text(stringResource(R.string.reminder_health_action_battery_list))
                }
                TextButton(onClick = { onAction(ReminderHealthAction.BATTERY_SETTINGS) }) {
                    Text(stringResource(R.string.reminder_health_action_battery))
                }
            }
            ReminderHealthAction.NOTIFICATION_SETTINGS -> TextButton(
                onClick = { onAction(ReminderHealthAction.NOTIFICATION_SETTINGS) },
            ) {
                Text(stringResource(R.string.reminder_health_action_notifications))
            }
            ReminderHealthAction.LIVE_UPDATE_SETTINGS -> TextButton(
                onClick = { onAction(ReminderHealthAction.LIVE_UPDATE_SETTINGS) },
            ) {
                Text(stringResource(R.string.reminder_health_action_live))
            }
            ReminderHealthAction.SYNC_NOW -> TextButton(
                onClick = { onAction(ReminderHealthAction.SYNC_NOW) },
            ) {
                Text(stringResource(R.string.reminder_health_action_sync))
            }
            ReminderHealthAction.NONE -> Unit
        }
    }
}

/**
 * 投递准时率卡：中位 / 最长 / 迟到次数三格，下面一行说明样本量与口径。
 */
@Composable
internal fun LatencyCard(
    state: ReminderCenterViewModel.UiState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BellSectionHeader(
            title = stringResource(R.string.reminder_latency_title),
            accentColor = MaterialTheme.colorScheme.secondary,
        )
        BellCard {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val latency = state.latency
                if (latency == null) {
                    Text(
                        text = stringResource(R.string.reminder_latency_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LatencyStat(
                            label = stringResource(R.string.reminder_latency_median),
                            value = formatDurationSeconds(latency.medianSeconds),
                            modifier = Modifier.weight(1f),
                        )
                        LatencyStat(
                            label = stringResource(R.string.reminder_latency_max),
                            value = formatDurationSeconds(latency.maxSeconds),
                            modifier = Modifier.weight(1f),
                        )
                        LatencyStat(
                            label = stringResource(R.string.reminder_latency_delayed),
                            value = latency.delayedCount.toString(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.reminder_latency_footnote,
                            state.sampleCount,
                            latency.delayedCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun LatencyStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 即将提醒的一行：左侧种类胶囊，中间标题与说明，右侧触发时刻。
 */
@Composable
internal fun UpcomingReminderRow(
    reminder: UpcomingReminder,
    modifier: Modifier = Modifier,
) {
    val label: String
    val container: androidx.compose.ui.graphics.Color
    val content: androidx.compose.ui.graphics.Color
    when (reminder.kind) {
        UpcomingReminderKind.COURSE -> {
            label = stringResource(R.string.reminder_kind_course)
            container = MaterialTheme.colorScheme.primaryContainer
            content = MaterialTheme.colorScheme.onPrimaryContainer
        }
        UpcomingReminderKind.TODO -> {
            label = stringResource(R.string.reminder_kind_todo)
            container = MaterialTheme.colorScheme.tertiaryContainer
            content = MaterialTheme.colorScheme.onTertiaryContainer
        }
        UpcomingReminderKind.EXAM -> {
            label = stringResource(R.string.reminder_kind_exam)
            container = MaterialTheme.colorScheme.errorContainer
            content = MaterialTheme.colorScheme.onErrorContainer
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(modifier = Modifier.width(52.dp)) {
            BellPill(
                text = label,
                containerColor = container,
                contentColor = content,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = reminder.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = reminder.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = Dates.formatLocalDateTime(reminder.atEpoch),
            style = MaterialTheme.typography.labelLarge.tabular(),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** 诊断导出卡：一行说明加一个按钮，导出过程用转圈替代按钮。 */
@Composable
internal fun DiagnosticsCard(
    exporting: Boolean,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BellSectionHeader(
            title = stringResource(R.string.reminder_diagnostics_title),
            accentColor = MaterialTheme.colorScheme.tertiary,
        )
        BellCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.BugReport,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.reminder_diagnostics_export),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.reminder_diagnostics_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (exporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    TextButton(onClick = onExport) {
                        Text(stringResource(R.string.reminder_health_action_export))
                    }
                }
            }
        }
    }
}

/** 秒数转可读时长：不足一分钟按秒，不足一小时按分，其余按小时加分。 */
internal fun formatDurationSeconds(seconds: Long): String = when {
    seconds < 60L -> "${seconds} 秒"
    seconds < 3600L -> {
        val minutes = seconds / 60L
        val rest = seconds % 60L
        if (rest == 0L) "$minutes 分" else "$minutes 分 $rest 秒"
    }
    else -> {
        val hours = seconds / 3600L
        val minutes = (seconds % 3600L) / 60L
        if (minutes == 0L) "$hours 小时" else "$hours 小时 $minutes 分"
    }
}
