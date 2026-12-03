package com.acgurl.cucbell.ui.todos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.parsing.todoTypeLabel
import com.acgurl.cucbell.sync.TodoIngestor
import com.acgurl.cucbell.util.Dates

/**
 * 畅课待办页（设计 §8.1 / M4）：按已过期/今天/明天/本周/更晚分组展示，支持查看详情与标记「重要」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodosScreen(
    modifier: Modifier = Modifier,
    deepLinkTodoId: Long? = null,
    onConsumeDeepLinkTodo: () -> Unit = {},
    onNeedsRenew: () -> Unit = {},
    viewModel: TodosViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(deepLinkTodoId) {
        val id = deepLinkTodoId
        if (id != null && id > 0L) {
            viewModel.openTodoById(id)
            onConsumeDeepLinkTodo()
        }
    }

    LaunchedEffect(state.message) {
        val msg = state.message
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.todos_title)) },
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
            if (state.totalCount == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.todos_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    state.groups.forEach { (group, groupItems) ->
                        item(
                            key = "header_${group.name}",
                            contentType = "group_header",
                        ) {
                            Text(
                                text = "${group.title}（${groupItems.size}）",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (group == TodoIngestor.TodoGroup.OVERDUE) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                            )
                        }

                        items(
                            items = groupItems,
                            key = { "todo_${it.id}" },
                            contentType = { "todo_item" },
                        ) { todo ->
                            TodoItemCard(
                                todo = todo,
                                isOverdue = group == TodoIngestor.TodoGroup.OVERDUE,
                                onClick = { viewModel.openTodoDetail(todo) },
                                onToggleImportant = { viewModel.toggleImportant(todo, context) },
                            )
                        }
                    }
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
            onToggleImportant = { viewModel.toggleImportant(selected, context) },
            onShowLiveIsland = { viewModel.showTodoInLiveIsland(selected, context) },
            onOpenInBrowser = { viewModel.openTodoInBrowser(selected, context) },
            onOpenUpload = { upload -> viewModel.openUpload(upload, context) },
            onNeedsRenew = onNeedsRenew,
        )
    }
}

@Composable
private fun TodoItemCard(
    todo: TodoEntity,
    isOverdue: Boolean,
    onClick: () -> Unit,
    onToggleImportant: () -> Unit,
) {
    val containerColor = if (isOverdue) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor),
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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    todo.courseName?.takeIf { it.isNotBlank() }?.let { course ->
                        Text(
                            text = course,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.extraSmall,
                    ) {
                        Text(
                            text = todoTypeLabel(todo.type),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = todo.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (todo.isLocked == true) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "已锁定",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val dueStr = todo.endAtEpoch?.let { Dates.formatLocalDateTime(it) } ?: "无截止时间"
                val relStr = Dates.formatRelativeRemaining(todo.endAtEpoch)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "截止：$dueStr",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        color = if (isOverdue) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        shape = MaterialTheme.shapes.extraSmall,
                    ) {
                        Text(
                            text = relStr,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isOverdue) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            IconButton(onClick = onToggleImportant) {
                Icon(
                    imageVector = if (todo.isImportant) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = stringResource(
                        if (todo.isImportant) R.string.todos_unmark_important else R.string.todos_mark_important,
                    ),
                    tint = if (todo.isImportant) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}
