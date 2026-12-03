package com.acgurl.cucbell.ui.home

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.AlarmLedgerEntity
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.ui.todos.TodoDetailSheet
import com.acgurl.cucbell.util.Dates

/**
 * 首页（设计 §8.1）：下一节课卡、明早闹钟状态卡（进入台账）、待办摘要卡、同步状态与立即同步。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenLedger: () -> Unit,
    onOpenTodos: () -> Unit,
    onOpenTimetable: () -> Unit,
    onNeedsRenew: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { viewModel.refresh(context) }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.home_refresh),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.syncing,
            onRefresh = { viewModel.refresh(context) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.syncing) {
                    item(key = "sync_progress", contentType = "progress") {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                if (state.needsRenew) {
                    item(key = "renew_banner", contentType = "banner") {
                        BannerCard(
                            message = stringResource(R.string.home_renew_banner),
                            actionLabel = stringResource(R.string.home_renew_action),
                            isError = true,
                            onAction = onNeedsRenew,
                        )
                    }
                }

                if (state.pendingAlarmCount > 0) {
                    item(key = "pending_alarms_banner", contentType = "banner") {
                        BannerCard(
                            message = stringResource(R.string.home_pending_alarm_banner, state.pendingAlarmCount),
                            actionLabel = stringResource(R.string.home_pending_alarm_action),
                            isError = false,
                            onAction = { viewModel.flushPendingAlarms(context) },
                        )
                    }
                }

                if (!state.statusMessage.isNullOrBlank()) {
                    item(key = "status_msg", contentType = "status_msg") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.statusMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = viewModel::clearStatusMessage) {
                                    Text("知道了")
                                }
                            }
                        }
                    }
                }

                item(key = "next_class_card", contentType = "card") {
                    TodayAndNextClassCard(state = state, onOpenTimetable = onOpenTimetable)
                }

                item(key = "alarm_status_card", contentType = "card") {
                    AlarmStatusCard(
                        state = state,
                        onOpenLedger = onOpenLedger,
                        onCreatePendingAlarms = { viewModel.flushPendingAlarms(context) },
                    )
                }

                item(key = "todo_summary_card", contentType = "card") {
                    TodoSummaryCard(
                        state = state,
                        onOpenTodos = onOpenTodos,
                        onSelectTodo = viewModel::openTodoDetail,
                    )
                }

                item(key = "sync_profile_card", contentType = "card") {
                    SyncAndProfileCard(state = state, context = context, onRefresh = viewModel::refresh)
                }
            }
        }
    }

    state.selectedTodo?.let { selected ->
        TodoDetailSheet(
            todo = selected,
            loadState = state.detailLoadState,
            openingUploadId = state.openingUploadId,
            onDismiss = viewModel::closeTodoDetail,
            onRefreshDetail = viewModel::refreshSelectedDetail,
            onToggleImportant = { viewModel.toggleTodoImportant(selected, context) },
            onOpenInBrowser = { viewModel.openTodoInBrowser(selected, context) },
            onOpenUpload = { upload -> viewModel.openUpload(upload, context) },
            onNeedsRenew = onNeedsRenew,
        )
    }
}

@Composable
private fun BannerCard(
    message: String,
    actionLabel: String,
    isError: Boolean,
    onAction: () -> Unit,
) {
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor, contentColor = contentColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (isError) Icons.Default.Warning else Icons.Default.Alarm,
                contentDescription = null,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAction) {
                Text(text = actionLabel, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TodayAndNextClassCard(
    state: HomeViewModel.HomeUiState,
    onOpenTimetable: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.home_today_courses, state.todayEvents.size),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenTimetable) {
                    Text("周课表")
                }
            }

            val next = state.nextClass
            if (next != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(
                            R.string.home_next_class_fmt,
                            next.startTime,
                            next.displayName,
                            next.room?.ifBlank { "地点待定" } ?: "地点待定",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (state.todayEvents.isEmpty()) {
                Text(
                    text = stringResource(R.string.home_today_free),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                for (ev in state.todayEvents) {
                    val roomText = ev.room?.takeIf { it.isNotBlank() } ?: "地点待定"
                    val badge = if (ev.isAdjusted) " [调]" else ""
                    Text(
                        text = "${ev.startTime}-${ev.endTime}  ${ev.displayName}$badge · $roomText",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun AlarmStatusCard(
    state: HomeViewModel.HomeUiState,
    onOpenLedger: () -> Unit,
    onCreatePendingAlarms: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Alarm,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.home_alarm_card_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenLedger) {
                    Text(stringResource(R.string.home_alarm_card_open))
                }
            }

            val nextAlarm = state.nextAlarm
            if (nextAlarm == null) {
                Text(
                    text = stringResource(R.string.home_alarm_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val timeStr = "%02d:%02d".format(nextAlarm.hour, nextAlarm.minute)
                val statusLabel = if (nextAlarm.status == AlarmLedgerEntity.STATUS_PENDING) "待创建" else "已创建"
                Text(
                    text = "下一条：$timeStr · ${nextAlarm.label}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "状态：$statusLabel · 已创建 ${state.writtenAlarmCount} 条 / 待创建 ${state.pendingAlarmCount} 条",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (state.pendingAlarmCount > 0) {
                Button(
                    onClick = onCreatePendingAlarms,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(text = stringResource(R.string.home_create_pending_alarms, state.pendingAlarmCount))
                }
            }
        }
    }
}

@Composable
private fun TodoSummaryCard(
    state: HomeViewModel.HomeUiState,
    onOpenTodos: () -> Unit,
    onSelectTodo: (TodoEntity) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.home_todos, state.activeTodoCount),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenTodos) {
                    Text(stringResource(R.string.home_todos_all))
                }
            }

            if (state.upcomingTodos.isEmpty()) {
                Text(
                    text = stringResource(R.string.home_todos_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                for (todo in state.upcomingTodos) {
                    val remaining = Dates.formatRelativeRemaining(todo.endAtEpoch)
                    val course = todo.courseName?.takeIf { it.isNotBlank() }?.let { "[$it] " } ?: ""
                    Text(
                        text = "$course${todo.title} · $remaining",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onSelectTodo(todo) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncAndProfileCard(
    state: HomeViewModel.HomeUiState,
    context: Context,
    onRefresh: (Context?) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val studentTitle = state.profile?.let { "${it.name}（${it.xh}）" }
                ?: stringResource(R.string.home_sync_status_title)
            Text(
                text = studentTitle,
                style = MaterialTheme.typography.titleMedium,
            )
            state.profile?.let { p ->
                val info = listOfNotNull(p.college, p.major, p.className).joinToString(" · ")
                if (info.isNotBlank()) {
                    Text(
                        text = info,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            state.semester?.let { sem ->
                val weekLabel = if (state.currentWeek > 0) "第 ${state.currentWeek} 周" else "非教学周"
                Text(
                    text = "${sem.name ?: sem.xnxqdm} · $weekLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            val bkjwSyncText = state.bkjwLastSync?.let { Dates.formatLocalDateTime(it) } ?: "未同步"
            val lmsSyncText = state.lmsLastSync?.let { Dates.formatLocalDateTime(it) } ?: "未同步"
            Text(
                text = "教务最近同步：$bkjwSyncText\n畅课最近同步：$lmsSyncText",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!state.lastSyncError.isNullOrBlank()) {
                Text(
                    text = "最近错误：${state.lastSyncError}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = { onRefresh(context) },
                enabled = !state.syncing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(text = stringResource(R.string.home_refresh))
            }
        }
    }
}
