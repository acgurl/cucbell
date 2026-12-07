package com.acgurl.cucbell.ui.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AlarmAdd
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.AlarmLedgerEntity
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellKpiTile
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.util.Dates

/**
 * 闹钟台账页（视觉层级重构版）：
 * 三列 KPI 概览 → 主次分明操作区 → 按状态分组（待创建 / 已写入 / 折叠历史） → 底部低干扰危险清理区。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(
    onBack: () -> Unit,
    viewModel: LedgerViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showConfirmDismissAll by remember { mutableStateOf(false) }

    val pendingEntries = remember(state.entries) {
        state.entries.filter { it.status == AlarmLedgerEntity.STATUS_PENDING }
    }
    val writtenEntries = remember(state.entries) {
        state.entries.filter { it.status == AlarmLedgerEntity.STATUS_WRITTEN }
    }
    val historyEntries = remember(state.entries) {
        state.entries.filter {
            it.status != AlarmLedgerEntity.STATUS_PENDING && it.status != AlarmLedgerEntity.STATUS_WRITTEN
        }
    }

    val hasActive = pendingEntries.isNotEmpty() || writtenEntries.isNotEmpty()
    var historyExpanded by remember(hasActive) { mutableStateOf(!hasActive) }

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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.ledger_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (state.entries.isNotEmpty()) {
                            Text(
                                text = "已建 ${writtenEntries.size} · 待建 ${pendingEntries.size} · 历史 ${historyEntries.size}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.systemClockAvailable) {
                item(key = "no_clock_warn", contentType = "banner") {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.ledger_no_system_clock),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }

            item(key = "kpi_row", contentType = "kpi") {
                LedgerKpiRow(
                    pendingCount = pendingEntries.size,
                    writtenCount = writtenEntries.size,
                    archivedCount = historyEntries.size,
                    modifier = Modifier.bellEntrance(index = 0, key = "ledger_kpi"),
                )
            }

            item(key = "ledger_actions", contentType = "actions") {
                LedgerActionsZone(
                    pendingCount = pendingEntries.size,
                    onFlushPending = { viewModel.flushPending(context) },
                    onRewriteWindow = { viewModel.rewriteWindow(context) },
                    onOpenClock = { viewModel.openSystemAlarms(context) },
                    modifier = Modifier.bellEntrance(index = 1, key = "ledger_actions"),
                )
            }

            if (state.entries.isEmpty()) {
                item(key = "ledger_empty", contentType = "empty") {
                    BellEmptyState(
                        icon = Icons.Default.Alarm,
                        title = stringResource(R.string.ledger_empty),
                        subtitle = "同步课表后将自动规划未来窗口内的早八闹钟",
                    )
                }
            } else {
                if (pendingEntries.isNotEmpty()) {
                    item(key = "header_pending", contentType = "header") {
                        BellSectionHeader(
                            title = "待创建",
                            count = pendingEntries.size,
                            accentColor = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    items(
                        items = pendingEntries,
                        key = { "pending_${it.dedupKey}" },
                        contentType = { "ledger_entry" },
                    ) { entry ->
                        LedgerEntryCard(
                            entry = entry,
                            accentColor = MaterialTheme.colorScheme.tertiary,
                            dimmed = false,
                            onCreate = { viewModel.createSingle(entry.dedupKey, context) },
                            onDismiss = { viewModel.dismissSingle(entry.dedupKey, context) },
                            modifier = Modifier.bellEntrance(index = 2, key = "ledger_${entry.dedupKey}"),
                        )
                    }
                }

                if (writtenEntries.isNotEmpty()) {
                    item(key = "header_written", contentType = "header") {
                        BellSectionHeader(
                            title = "已写入系统时钟",
                            count = writtenEntries.size,
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    items(
                        items = writtenEntries,
                        key = { "written_${it.dedupKey}" },
                        contentType = { "ledger_entry" },
                    ) { entry ->
                        LedgerEntryCard(
                            entry = entry,
                            accentColor = MaterialTheme.colorScheme.primary,
                            dimmed = false,
                            onCreate = { viewModel.createSingle(entry.dedupKey, context) },
                            onDismiss = { viewModel.dismissSingle(entry.dedupKey, context) },
                            modifier = Modifier.bellEntrance(index = 2, key = "ledger_${entry.dedupKey}"),
                        )
                    }
                }

                if (historyEntries.isNotEmpty()) {
                    item(key = "header_history", contentType = "header") {
                        BellSectionHeader(
                            title = "历史记录",
                            count = historyEntries.size,
                            accentColor = MaterialTheme.colorScheme.outline,
                            actionLabel = if (historyExpanded) "收起" else "展开",
                            onAction = { historyExpanded = !historyExpanded },
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    if (historyExpanded) {
                        items(
                            items = historyEntries,
                            key = { "history_${it.dedupKey}" },
                            contentType = { "ledger_entry" },
                        ) { entry ->
                            LedgerEntryCard(
                                entry = entry,
                                accentColor = MaterialTheme.colorScheme.outlineVariant,
                                dimmed = true,
                                onCreate = { viewModel.createSingle(entry.dedupKey, context) },
                                onDismiss = { viewModel.dismissSingle(entry.dedupKey, context) },
                            )
                        }
                    }
                }

                item(key = "danger_zone", contentType = "danger") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = { showConfirmDismissAll = true },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.ledger_dismiss_all))
                        }
                        Text(
                            text = "清理操作会尝试向系统时钟发送解除请求并清空本地台账，部分厂商时钟需在系统时钟中手动核对。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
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
private fun LedgerKpiRow(
    pendingCount: Int,
    writtenCount: Int,
    archivedCount: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BellKpiTile(
            title = "待创建",
            value = "$pendingCount",
            subtitle = if (pendingCount > 0) "需手动确认" else "已全部同步",
            icon = Icons.Default.AlarmAdd,
            containerColor = if (pendingCount > 0) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            contentColor = if (pendingCount > 0) {
                MaterialTheme.colorScheme.onTertiaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            accentColor = if (pendingCount > 0) {
                MaterialTheme.colorScheme.tertiary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        BellKpiTile(
            title = "已创建",
            value = "$writtenCount",
            subtitle = "时钟已生效",
            icon = Icons.Default.CheckCircle,
            containerColor = if (writtenCount > 0) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            contentColor = if (writtenCount > 0) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            accentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        BellKpiTile(
            title = "已归档",
            value = "$archivedCount",
            subtitle = "过期或已解除",
            icon = Icons.Default.History,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
            accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun LedgerActionsZone(
    pendingCount: Int,
    onFlushPending: () -> Unit,
    onRewriteWindow: () -> Unit,
    onOpenClock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (pendingCount > 0) {
            Button(
                onClick = onFlushPending,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(stringResource(R.string.ledger_flush_pending, pendingCount))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilledTonalButton(
                onClick = onRewriteWindow,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Text(
                    text = stringResource(R.string.ledger_rewrite_window),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = onOpenClock,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Text(
                    text = stringResource(R.string.ledger_open_clock),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LedgerEntryCard(
    entry: AlarmLedgerEntity,
    accentColor: Color,
    dimmed: Boolean,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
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
        AlarmLedgerEntity.TYPE_EXAM_ALARM -> "考前提醒"
        else -> entry.type
    }

    BellCard(
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.alpha(if (dimmed) 0.72f else 1f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accentColor),
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "%02d:%02d".format(entry.hour, entry.minute),
                        style = MaterialTheme.typography.headlineSmall.tabular().copy(
                            fontSize = 24.sp,
                            lineHeight = 28.sp,
                        ),
                        fontWeight = FontWeight.Bold,
                    )
                    BellPill(
                        text = "$typeText · $statusText",
                        containerColor = when (entry.status) {
                            AlarmLedgerEntity.STATUS_PENDING -> MaterialTheme.colorScheme.tertiaryContainer
                            AlarmLedgerEntity.STATUS_WRITTEN -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = when (entry.status) {
                            AlarmLedgerEntity.STATUS_PENDING -> MaterialTheme.colorScheme.onTertiaryContainer
                            AlarmLedgerEntity.STATUS_WRITTEN -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Text(
                    text = entry.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "触发：${Dates.formatLocalDateTime(entry.triggerAtEpoch)}",
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when (entry.status) {
                AlarmLedgerEntity.STATUS_PENDING -> {
                    Row(
                        modifier = Modifier.padding(end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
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
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.padding(end = 4.dp),
                    ) {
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
                        TextButton(
                            onClick = onCreate,
                            modifier = Modifier.padding(end = 4.dp),
                        ) {
                            Text("创建")
                        }
                    }
                }
            }
        }
    }
}
