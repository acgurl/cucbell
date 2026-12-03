package com.acgurl.cucbell.ui.ledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.AlarmLedgerEntity
import com.acgurl.cucbell.util.Dates

/**
 * 闹钟台账页（设计 §6.5 / §8.1 / M3）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(
    onBack: () -> Unit,
    viewModel: LedgerViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showConfirmDismissAll by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        val msg = state.message
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.ledger_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.openSystemAlarms(context) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = stringResource(R.string.ledger_open_clock),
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
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!state.systemClockAvailable) {
                item(key = "no_clock_warn", contentType = "banner") {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.ledger_no_system_clock),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            item(key = "ledger_actions", contentType = "actions") {
                LedgerActionsCard(
                    entries = state.entries,
                    onFlushPending = { viewModel.flushPending(context) },
                    onRewriteWindow = { viewModel.rewriteWindow(context) },
                    onOpenClock = { viewModel.openSystemAlarms(context) },
                    onDismissAll = { showConfirmDismissAll = true },
                )
            }

            if (state.entries.isEmpty()) {
                item(key = "ledger_empty", contentType = "empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.ledger_empty),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(
                    items = state.entries,
                    key = { it.dedupKey },
                    contentType = { "ledger_entry" },
                ) { entry ->
                    LedgerEntryCard(
                        entry = entry,
                        onCreate = { viewModel.createSingle(entry.dedupKey, context) },
                        onDismiss = { viewModel.dismissSingle(entry.dedupKey, context) },
                    )
                }
            }
        }
    }

    if (showConfirmDismissAll) {
        AlertDialog(
            onDismissRequest = { showConfirmDismissAll = false },
            title = { Text("清理全部 [CUC] 闹钟") },
            text = { Text("将尝试向系统时钟发送解除请求并重置台账。部分手机厂商时钟可能不支持按标签批量解除，届时请点击「打开系统时钟」手动核对。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirmDismissAll = false
                        viewModel.dismissAllCuc(context)
                    },
                ) {
                    Text("确认清理", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDismissAll = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun LedgerActionsCard(
    entries: List<AlarmLedgerEntity>,
    onFlushPending: () -> Unit,
    onRewriteWindow: () -> Unit,
    onOpenClock: () -> Unit,
    onDismissAll: () -> Unit,
) {
    val written = entries.count { it.status == AlarmLedgerEntity.STATUS_WRITTEN }
    val pending = entries.count { it.status == AlarmLedgerEntity.STATUS_PENDING }
    val expired = entries.count { it.status == AlarmLedgerEntity.STATUS_EXPIRED }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "台账概览：已创建 $written · 待创建 $pending · 已过期 $expired",
                style = MaterialTheme.typography.titleSmall,
            )
            if (pending > 0) {
                Button(
                    onClick = onFlushPending,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(stringResource(R.string.ledger_flush_pending, pending))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onRewriteWindow,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text(stringResource(R.string.ledger_rewrite_window))
                }
                OutlinedButton(
                    onClick = onOpenClock,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text(stringResource(R.string.ledger_open_clock))
                }
            }
            OutlinedButton(
                onClick = onDismissAll,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(
                    text = stringResource(R.string.ledger_dismiss_all),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun LedgerEntryCard(
    entry: AlarmLedgerEntity,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val statusText = when (entry.status) {
        AlarmLedgerEntity.STATUS_WRITTEN -> "已创建"
        AlarmLedgerEntity.STATUS_PENDING -> "待创建"
        AlarmLedgerEntity.STATUS_EXPIRED -> "已过期"
        AlarmLedgerEntity.STATUS_DISMISSED -> "已解除"
        else -> entry.status
    }
    val typeText = when (entry.type) {
        AlarmLedgerEntity.TYPE_EARLY_EIGHT -> "滚动早八"
        AlarmLedgerEntity.TYPE_WEEKLY_EARLY_EIGHT -> "每周循环"
        AlarmLedgerEntity.TYPE_TODO_ALARM -> "重要待办"
        else -> entry.type
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "%02d:%02d".format(entry.hour, entry.minute),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.extraSmall,
                    ) {
                        Text(
                            text = "$typeText · $statusText",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = entry.label,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "触发：${Dates.formatLocalDateTime(entry.triggerAtEpoch)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (entry.status) {
                AlarmLedgerEntity.STATUS_PENDING -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(
                            onClick = onCreate,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text("创建")
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.AlarmOff,
                                contentDescription = "跳过此闹钟",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                AlarmLedgerEntity.STATUS_WRITTEN -> {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.AlarmOff,
                            contentDescription = "解除此闹钟",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                AlarmLedgerEntity.STATUS_DISMISSED -> {
                    val canRecreate = entry.type == AlarmLedgerEntity.TYPE_WEEKLY_EARLY_EIGHT ||
                        entry.triggerAtEpoch > System.currentTimeMillis()
                    if (canRecreate) {
                        TextButton(onClick = onCreate) {
                            Text("创建")
                        }
                    }
                }
            }
        }
    }
}
