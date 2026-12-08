package com.acgurl.cucbell.ui.todos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.annotation.StringRes
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.parsing.PortalAdminTodo
import com.acgurl.cucbell.parsing.todoTypeLabel
import com.acgurl.cucbell.sync.TodoIngestor
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.bellBounce
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.util.Dates

private enum class TodoFilter(@StringRes val labelRes: Int) {
    ALL(R.string.todos_filter_all),
    ACTIVE(R.string.todos_filter_active),
    IMPORTANT(R.string.todos_filter_important),
    OVERDUE(R.string.todos_filter_overdue),
}

/**
 * 畅课待办页（视觉层级重构版）：
 * 顶部状态摘要 + 筛选芯片栏 + 语义色条分组卡片 + 详情 BottomSheet。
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
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val adminSnapshot by viewModel.adminSnapshot.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedFilter by rememberSaveable { mutableStateOf(TodoFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }

    val allTodos = remember(state.groups) { state.groups.values.flatten() }
    val overdueCount = state.groups[TodoIngestor.TodoGroup.OVERDUE]?.size ?: 0
    val activeCount = state.totalCount - overdueCount
    val importantCount = remember(allTodos) { allTodos.count { it.isImportant } }
    val adminTodos = adminSnapshot.items
    val showAdminSection = adminTodos.isNotEmpty() &&
        (state.totalCount == 0 || selectedFilter == TodoFilter.ALL || selectedFilter == TodoFilter.ACTIVE)

    val filteredGroups = remember(state.groups, selectedFilter, query) {
        val base = when (selectedFilter) {
            TodoFilter.ALL -> state.groups
            TodoFilter.ACTIVE -> state.groups.filterKeys { it != TodoIngestor.TodoGroup.OVERDUE }
            TodoFilter.IMPORTANT -> state.groups
                .mapValues { (_, list) -> list.filter { it.isImportant } }
                .filterValues { it.isNotEmpty() }
            TodoFilter.OVERDUE -> state.groups.filterKeys { it == TodoIngestor.TodoGroup.OVERDUE }
        }
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            base
        } else {
            base.mapValues { (_, list) ->
                list.filter { todo ->
                    todo.title.contains(keyword, ignoreCase = true) ||
                        todo.courseName?.contains(keyword, ignoreCase = true) == true ||
                        todo.courseCode?.contains(keyword, ignoreCase = true) == true
                }
            }.filterValues { it.isNotEmpty() }
        }
    }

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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.todos_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (state.totalCount > 0) {
                            Text(
                                text = stringResource(R.string.ui_todos_001, activeCount, importantCount),
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    BellRefreshAction(
                        refreshing = state.syncing,
                        contentDescription = stringResource(R.string.home_refresh),
                        onClick = { viewModel.refresh(context) },
                    )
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
            if (state.totalCount == 0 && adminTodos.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    BellEmptyState(
                        icon = Icons.Default.Checklist,
                        title = stringResource(R.string.todos_empty),
                        subtitle = stringResource(R.string.ui_todos_002),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (showAdminSection) {
                        item(key = "admin_header", contentType = "admin_header") {
                            BellSectionHeader(
                                title = stringResource(R.string.todos_admin_title),
                                count = adminTodos.size,
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .bellEntrance(index = 0, key = "todos_admin_hdr"),
                            )
                        }
                        items(
                            items = adminTodos,
                            key = { "admin_${it.id ?: "${it.title}|${it.time}"}" },
                            contentType = { "admin_item" },
                        ) { todo ->
                            AdminTodoCard(
                                todo = todo,
                                onClick = { viewModel.openAdminTodo(todo, context) },
                                modifier = Modifier.bellEntrance(index = 1, key = "admin_card_${todo.id ?: todo.title}"),
                            )
                        }
                    }

                    if (state.totalCount > 0) {
                        item(key = "todos_search", contentType = "search") {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                placeholder = { Text(stringResource(R.string.todos_search_placeholder)) },
                                leadingIcon = {
                                    Icon(Icons.Default.Search, contentDescription = null)
                                },
                                trailingIcon = {
                                    if (query.isNotEmpty()) {
                                        IconButton(onClick = { query = "" }) {
                                            Icon(
                                                Icons.Default.Clear,
                                                contentDescription = stringResource(R.string.todos_search_clear),
                                            )
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        item(key = "filter_chips", contentType = "filter") {
                            LazyRow(
                                modifier = Modifier.bellEntrance(index = 0, key = "todos_filters"),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(vertical = 4.dp),
                            ) {
                                items(
                                    items = TodoFilter.entries,
                                    key = { it.name },
                                ) { filter ->
                                    val count = when (filter) {
                                        TodoFilter.ALL -> state.totalCount
                                        TodoFilter.ACTIVE -> activeCount
                                        TodoFilter.IMPORTANT -> importantCount
                                        TodoFilter.OVERDUE -> overdueCount
                                    }
                                    FilterChip(
                                        selected = selectedFilter == filter,
                                        onClick = { selectedFilter = filter },
                                        label = {
                                            Text(
                                                text = "${stringResource(filter.labelRes)} $count",
                                                style = MaterialTheme.typography.labelLarge.tabular(),
                                            )
                                        },
                                        modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                                    )
                                }
                            }
                        }

                        if (filteredGroups.isEmpty()) {
                            item(key = "filtered_empty", contentType = "empty") {
                                BellEmptyState(
                                    icon = if (query.isBlank()) Icons.Default.FilterList else Icons.Default.Search,
                                    title = if (query.isBlank()) {
                                        stringResource(R.string.ui_todos_003)
                                    } else {
                                        stringResource(R.string.todos_search_empty)
                                    },
                                    subtitle = if (query.isBlank()) {
                                        stringResource(R.string.ui_todos_004)
                                    } else {
                                        stringResource(R.string.todos_search_empty_subtitle)
                                    },
                                )
                            }
                        } else {
                            filteredGroups.entries.forEachIndexed { groupIdx, (group, groupItems) ->
                                item(
                                    key = "header_${group.name}",
                                    contentType = "group_header",
                                ) {
                                    BellSectionHeader(
                                        title = group.title,
                                        count = groupItems.size,
                                        accentColor = groupAccentColor(group),
                                        modifier = Modifier
                                            .padding(top = if (groupIdx == 0) 4.dp else 10.dp)
                                            .bellEntrance(index = groupIdx + 1, key = "todos_hdr_${group.name}"),
                                    )
                                }

                                items(
                                    items = groupItems,
                                    key = { "todo_${it.id}" },
                                    contentType = { "todo_item" },
                                ) { todo ->
                                    TodoItemCard(
                                        todo = todo,
                                        group = group,
                                        accentColor = groupAccentColor(group),
                                        onClick = { viewModel.openTodoDetail(todo) },
                                        onToggleImportant = { viewModel.toggleImportant(todo, context) },
                                        modifier = Modifier.bellEntrance(index = 2, key = "todo_card_${todo.id}"),
                                    )
                                }
                            }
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
private fun groupAccentColor(group: TodoIngestor.TodoGroup): Color = when (group) {
    TodoIngestor.TodoGroup.OVERDUE -> MaterialTheme.colorScheme.error
    TodoIngestor.TodoGroup.TODAY -> MaterialTheme.colorScheme.error
    TodoIngestor.TodoGroup.TOMORROW -> MaterialTheme.colorScheme.tertiary
    TodoIngestor.TodoGroup.THIS_WEEK -> MaterialTheme.colorScheme.primary
    TodoIngestor.TodoGroup.LATER, TodoIngestor.TodoGroup.NO_DEADLINE -> MaterialTheme.colorScheme.outline
}

/**
 * 学校行政待办卡片：只有标题、来源、状态与创建时间，没有截止时间；
 * 点击在系统浏览器打开学校页面，App 内不做任何写操作。
 */
@Composable
private fun AdminTodoCard(
    todo: PortalAdminTodo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = todo.title ?: stringResource(R.string.todos_admin_title),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val hasMeta = !todo.source.isNullOrBlank() || !todo.status.isNullOrBlank()
                if (hasMeta) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        todo.source?.takeIf { it.isNotBlank() }?.let { source ->
                            BellPill(
                                text = source,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        todo.status?.takeIf { it.isNotBlank() }?.let { status ->
                            BellPill(
                                text = status,
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                }
                todo.time?.takeIf { it.isNotBlank() }?.let { time ->
                    Text(
                        text = time,
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TodoItemCard(
    todo: TodoEntity,
    group: TodoIngestor.TodoGroup,
    accentColor: Color,
    onClick: () -> Unit,
    onToggleImportant: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isOverdue = group == TodoIngestor.TodoGroup.OVERDUE
    val isUrgent = isOverdue || group == TodoIngestor.TodoGroup.TODAY
    val containerColor = if (isOverdue) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    BellCard(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        containerColor = containerColor,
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
                    .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    BellPill(
                        text = todoTypeLabel(todo.type),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (todo.isLocked == true) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = stringResource(R.string.ui_inet_026),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                Text(
                    text = todo.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                val dueStr = todo.endAtEpoch?.let { Dates.formatLocalDateTime(it) } ?: stringResource(R.string.ui_todo_002)
                val relStr = Dates.formatRelativeRemaining(todo.endAtEpoch)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = dueStr,
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    BellPill(
                        text = relStr,
                        containerColor = when {
                            isUrgent -> MaterialTheme.colorScheme.errorContainer
                            group == TodoIngestor.TodoGroup.TOMORROW -> MaterialTheme.colorScheme.tertiaryContainer
                            else -> MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = when {
                            isUrgent -> MaterialTheme.colorScheme.onErrorContainer
                            group == TodoIngestor.TodoGroup.TOMORROW -> MaterialTheme.colorScheme.onTertiaryContainer
                            else -> MaterialTheme.colorScheme.onSecondaryContainer
                        },
                    )
                }
            }

            IconButton(
                onClick = onToggleImportant,
                modifier = Modifier.padding(end = 4.dp),
            ) {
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
                    modifier = Modifier.bellBounce(todo.isImportant, amplitude = 0.28f),
                )
            }
        }
    }
}
