package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.ui.components.BellDetailTopBar
import com.acgurl.cucbell.ui.components.BellRenewBanner
import com.acgurl.cucbell.parsing.MessageDetail
import com.acgurl.cucbell.parsing.MessageItem
import com.acgurl.cucbell.parsing.formatFileSize
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.tabular
import androidx.compose.ui.res.stringResource
import com.acgurl.cucbell.R

/**
 * 消息中心全页：应用筛选 + 仅未读 + 分页列表 + 详情 Sheet（只读，不改变已读状态）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(
    onBack: () -> Unit,
    onNeedsRenew: () -> Unit,
    viewModel: MessagesViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            BellDetailTopBar(
                title = stringResource(R.string.ui_campus_033),
                subtitle = if (state.total > 0) {
                    stringResource(R.string.ui_messages_001, state.items.size, state.total, state.unreadCount)
                } else {
                    null
                },
                onBack = onBack,
                actions = {
                    BellRefreshAction(
                        refreshing = state.loading,
                        contentDescription = stringResource(R.string.ui_messages_002),
                        onClick = viewModel::refresh,
                    )
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.loading,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.casNeedsRenew) {
                    item(key = "messages_renew") {
                        BellRenewBanner(onRenew = onNeedsRenew)
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    item(key = "messages_error") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = viewModel::clearError) {
                                    Text(stringResource(R.string.ui_card_002))
                                }
                            }
                        }
                    }
                }

                item(key = "messages_filters") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item(key = "filter_unread") {
                            FilterChip(
                                selected = state.unreadOnly,
                                onClick = viewModel::toggleUnreadOnly,
                                label = { Text(stringResource(R.string.ui_messages_003)) },
                            )
                        }
                        item(key = "app_all") {
                            FilterChip(
                                selected = state.selectedAppId == null,
                                onClick = { viewModel.selectApp(null) },
                                label = { Text(stringResource(R.string.ui_messages_004)) },
                            )
                        }
                        items(
                            items = state.apps.filter { !it.appId.isNullOrBlank() && !it.name.isNullOrBlank() },
                            key = { it.appId ?: it.name.orEmpty() },
                        ) { app ->
                            FilterChip(
                                selected = state.selectedAppId == app.appId,
                                onClick = { viewModel.selectApp(app.appId) },
                                label = {
                                    val unread = app.unread?.takeIf { it > 0 }
                                    Text(if (unread != null) "${app.name} $unread" else app.name.orEmpty())
                                },
                            )
                        }
                    }
                }

                if (state.items.isEmpty() && !state.loading) {
                    item(key = "messages_empty") {
                        BellCard {
                            BellEmptyState(
                                icon = Icons.Default.MarkEmailUnread,
                                title = if (state.unreadOnly) stringResource(R.string.ui_messages_005) else stringResource(R.string.ui_messages_006),
                                subtitle = stringResource(R.string.ui_messages_007),
                            )
                        }
                    }
                } else {
                    items(
                        items = state.items,
                        key = { it.id ?: "${it.msgId}_${it.sendTime}" },
                    ) { message ->
                        MessageListCard(
                            message = message,
                            onClick = { viewModel.openMessage(message) },
                            modifier = Modifier.bellEntrance(index = 1, key = "msg_${message.id}"),
                        )
                    }
                }

                if (state.page < state.totalPages) {
                    item(key = "messages_load_more") {
                        OutlinedButton(
                            onClick = viewModel::loadMore,
                            enabled = !state.loadingMore,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            if (state.loadingMore) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(stringResource(R.string.ui_card_008, state.items.size, state.total))
                        }
                    }
                }
            }
        }
    }

    state.selectedMessage?.let { message ->
        MessageDetailSheet(
            message = message,
            loadState = state.detailLoadState,
            onDismiss = viewModel::closeMessageDetail,
            onOpenLink = { url -> viewModel.openMessageLink(url, context) },
            onNeedsRenew = onNeedsRenew,
        )
    }
}

@Composable
private fun MessageListCard(
    message: MessageItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 7.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        if (!message.read) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                message.appName?.takeIf { it.isNotBlank() }?.let { app ->
                    BellPill(
                        text = app,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Text(
                    text = message.title.orEmpty().ifBlank { stringResource(R.string.ui_messages_008) },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (!message.read) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                message.content?.takeIf { it.isNotBlank() }?.let { content ->
                    Text(
                        text = content,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                message.sendTime?.takeIf { it.isNotBlank() }?.let { time ->
                    Text(
                        text = time,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageDetailSheet(
    message: MessageItem,
    loadState: MessageDetailLoadState,
    onDismiss: () -> Unit,
    onOpenLink: (String?) -> Unit,
    onNeedsRenew: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = message.title.orEmpty().ifBlank { stringResource(R.string.ui_messages_008) },
                style = MaterialTheme.typography.titleLarge,
            )
            val meta = listOfNotNull(
                message.appName?.takeIf { it.isNotBlank() },
                message.sendTime?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when (loadState) {
                is MessageDetailLoadState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                is MessageDetailLoadState.Error -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = loadState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        if (loadState.sessionExpired) {
                            OutlinedButton(
                                onClick = onNeedsRenew,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                            ) {
                                Text(stringResource(R.string.ui_courses_006))
                            }
                        }
                    }
                }

                is MessageDetailLoadState.Loaded -> {
                    MessageDetailBody(
                        detail = loadState.detail,
                        onOpenLink = onOpenLink,
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun MessageDetailBody(
    detail: MessageDetail,
    onOpenLink: (String?) -> Unit,
) {
    if (detail.channels.isNotEmpty()) {
        Text(
            text = stringResource(R.string.ui_messages_009, detail.channels.joinToString("、")),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    detail.content?.takeIf { it.isNotBlank() }?.let { content ->
        SelectionContainer {
            Text(
                text = content,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }

    if (detail.attachments.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            detail.attachments.forEach { att ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.AttachFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = listOfNotNull(att.name, formatFileSize(att.size)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = stringResource(R.string.ui_messages_010),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    val link = detail.mobileUrl?.takeIf { it.isNotBlank() } ?: detail.pcUrl?.takeIf { it.isNotBlank() }
    if (link != null) {
        OutlinedButton(
            onClick = { onOpenLink(link) },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(detail.urlDesc?.takeIf { it.isNotBlank() } ?: stringResource(R.string.ui_messages_011))
        }
    }
}
