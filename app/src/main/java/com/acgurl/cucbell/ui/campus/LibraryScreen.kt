package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EventSeat
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.LibraryDatabase
import com.acgurl.cucbell.parsing.LibraryNewsItem
import com.acgurl.cucbell.parsing.LibraryOverview
import com.acgurl.cucbell.parsing.LibrarySeatBreachPage
import com.acgurl.cucbell.parsing.LibrarySeatRecord
import com.acgurl.cucbell.parsing.LibrarySeatRecordPage
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellHeroSurface
import com.acgurl.cucbell.ui.components.bellAnimatedProgress
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.util.Dates

/**
 * 智慧图书馆详情页（实时在馆人数 / 座位余量 / 室温 + 馆内资讯 + 数据库导航）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onBack: () -> Unit,
    viewModel: LibraryViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.campus_library_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        state.updatedAt?.let { ts ->
                            Text(
                                text = "更新于 ${Dates.formatLocalDateTime(ts)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    BellRefreshAction(
                        refreshing = state.refreshing,
                        contentDescription = "刷新图书馆数据",
                        onClick = viewModel::refresh,
                    )
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (!state.statusMessage.isNullOrBlank()) {
                    item(key = "status_msg") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.statusMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = viewModel::clearStatusMessage) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "关闭提示",
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "library_hero") {
                    LibraryOverviewHeroCard(overview = state.overview)
                }

                item(key = "library_tabs") {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val tabs = listOf(
                            LibraryTab.NEWS to "馆内资讯",
                            LibraryTab.SEATS to "我的预约",
                            LibraryTab.DATABASES to "数据库导航",
                        )
                        tabs.forEachIndexed { index, (tab, label) ->
                            SegmentedButton(
                                selected = state.activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
                            ) {
                                Text(text = label, maxLines = 1)
                            }
                        }
                    }
                }

                if (state.activeTab == LibraryTab.NEWS) {
                    if (state.newsItems.isEmpty() && !state.refreshing) {
                        item(key = "news_empty") {
                            BellCard {
                                BellEmptyState(
                                    icon = Icons.Default.LocalLibrary,
                                    title = "暂无馆内资讯",
                                    subtitle = "下拉刷新获取最新图书馆公告与讲座信息",
                                )
                            }
                        }
                    } else {
                        item(key = "news_card") {
                            LibraryNewsListCard(
                                items = state.newsItems,
                                onOpenItem = { item -> viewModel.openUrl(item.url, context) },
                            )
                        }
                        if (state.newsPage < state.newsTotalPages) {
                            item(key = "load_more_news") {
                                OutlinedButton(
                                    onClick = viewModel::loadMoreNews,
                                    enabled = !state.loadingMoreNews,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp),
                                ) {
                                    if (state.loadingMoreNews) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Text("加载更多资讯")
                                }
                            }
                        }
                    }
                } else if (state.activeTab == LibraryTab.DATABASES) {
                    item(key = "db_search") {
                        OutlinedTextField(
                            value = state.dbSearchQuery,
                            onValueChange = viewModel::updateDbSearch,
                            placeholder = { Text("搜索数据库名称、别名或学科") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (state.dbSearchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.updateDbSearch("") }) {
                                        Icon(Icons.Default.Clear, contentDescription = "清除搜索")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (!state.databasesLoaded) {
                        item(key = "db_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    } else if (state.filteredDatabases.isEmpty()) {
                        item(key = "db_empty") {
                            BellCard {
                                BellEmptyState(
                                    icon = Icons.AutoMirrored.Filled.MenuBook,
                                    title = "未找到匹配的数据库",
                                    subtitle = "可尝试更换关键词或清除筛选",
                                )
                            }
                        }
                    } else {
                        items(state.filteredDatabases, key = { it.id }) { db ->
                            DatabaseRowCard(
                                db = db,
                                onClick = { viewModel.openDatabase(db) },
                                modifier = Modifier.bellEntrance(index = 1, key = "libdb_${db.id}"),
                            )
                        }
                    }
                } else {
                    when (val seatState = state.seatRecordsState) {
                        is SeatRecordsLoadState.Idle -> item(key = "seat_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        }

                        is SeatRecordsLoadState.Loading -> item(key = "seat_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        }

                        is SeatRecordsLoadState.Error -> item(key = "seat_error") {
                            BellCard {
                                BellEmptyState(
                                    icon = Icons.Default.EventSeat,
                                    title = "无法加载座位预约记录",
                                    subtitle = seatState.message,
                                )
                            }
                        }

                        is SeatRecordsLoadState.Loaded -> {
                            val records = seatState.records
                            item(key = "seat_current") {
                                SeatCurrentCard(record = records.current)
                            }
                            item(key = "seat_recent") {
                                SeatRecentCard(records = records.recent)
                            }
                            item(key = "seat_history") {
                                SeatHistoryCard(page = records.history)
                            }
                            item(key = "seat_breach") {
                                SeatBreachCard(page = records.breach)
                            }
                            val historyHasMore = records.history?.let { it.items.size < it.total } == true
                            val breachHasMore = records.breach?.let { it.items.size < it.total } == true
                            if (historyHasMore || breachHasMore) {
                                item(key = "seat_load_more") {
                                    OutlinedButton(
                                        onClick = viewModel::loadMoreSeatRecords,
                                        enabled = !state.loadingMoreSeatRecords,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 48.dp),
                                    ) {
                                        if (state.loadingMoreSeatRecords) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text("加载更多预约记录")
                                    }
                                }
                            }
                            if (records.sectionErrors.isNotEmpty()) {
                                item(key = "seat_section_errors") {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        shape = RoundedCornerShape(14.dp),
                                    ) {
                                        Text(
                                            text = "部分记录未取到：${records.sectionErrors.joinToString("；")}",
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(12.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    state.selectedDatabase?.let { db ->
        DatabaseDetailSheet(
            db = db,
            loadState = state.detailLoadState,
            onOpenUrl = { url -> viewModel.openUrl(url, context) },
            onDismiss = viewModel::closeDatabaseDetail,
        )
    }
}

@Composable
private fun LibraryOverviewHeroCard(overview: LibraryOverview?) {
    BellHeroSurface(shape = RoundedCornerShape(22.dp)) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "图书馆实时运行",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                overview?.avgTemperature?.takeIf { it.isNotBlank() }?.let { temp ->
                    BellPill(
                        text = "$temp °C",
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Thermostat,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                            )
                        },
                    )
                }
            }

            if (overview == null) {
                Text(
                    text = "下拉刷新获取实时在馆人数与空座状态",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            } else {
                overview.occupancy?.let { occ ->
                    if (overview.occupancyEstimatedFromSeats) {
                        RatioProgressBlock(
                            label = "在馆人数（按座位预约估算）",
                            valueText = "约 ${occ.current} 人",
                            progress = occ.occupancyRate,
                        )
                    } else {
                        RatioProgressBlock(
                            label = "在馆人数",
                            valueText = "${occ.current} / ${occ.total}",
                            progress = occ.occupancyRate,
                        )
                    }
                }
                overview.seats?.let { seats ->
                    RatioProgressBlock(
                        label = "座位占用（余 ${seats.remaining} 座）",
                        valueText = "${seats.current} / ${seats.total}",
                        progress = seats.occupancyRate,
                    )
                }
                if (overview.occupancy == null && overview.seats == null) {
                    Text(
                        text = "暂未获取到在馆人数与空座数据，可下拉重试",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
            }
        }
    }
}

@Composable
private fun RatioProgressBlock(
    label: String,
    valueText: String,
    progress: Float,
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodySmall.tabular(),
                fontWeight = FontWeight.Bold,
            )
        }
        val animated = bellAnimatedProgress(progress)
        LinearProgressIndicator(
            progress = { animated },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(999.dp)),
            trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.35f),
        )
    }
}

@Composable
private fun LibraryNewsListCard(
    items: List<LibraryNewsItem>,
    onOpenItem: (LibraryNewsItem) -> Unit,
) {
    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            items.forEachIndexed { index, item ->
                Surface(
                    onClick = { onOpenItem(item) },
                    color = androidx.compose.ui.graphics.Color.Transparent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = listOfNotNull(item.author, item.publishTime).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (index < items.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DatabaseRowCard(
    db: LibraryDatabase,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(onClick = onClick, modifier = modifier) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = db.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (db.isNew) {
                    BellPill(
                        text = "新",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
            db.aliases?.takeIf { it.isNotBlank() }?.let { alias ->
                Text(
                    text = alias,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                db.languages?.let {
                    BellPill(
                        text = it,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                db.resourceTypes?.let {
                    BellPill(
                        text = it,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                db.procurementModes?.let {
                    BellPill(
                        text = it,
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatabaseDetailSheet(
    db: LibraryDatabase,
    loadState: DatabaseDetailLoadState,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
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
                text = db.name,
                style = MaterialTheme.typography.titleLarge,
            )
            when (loadState) {
                is DatabaseDetailLoadState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                is DatabaseDetailLoadState.Error -> {
                    Text(
                        text = loadState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                is DatabaseDetailLoadState.Loaded -> {
                    val detail = loadState.detail
                    detail.importantNotice?.let { notice ->
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = notice,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                    detail.introText?.let { intro ->
                        Text(
                            text = intro,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    detail.instructions?.let { inst ->
                        Text(
                            text = "使用说明：$inst",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (detail.portals.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            detail.portals.forEach { portal ->
                                Button(
                                    onClick = { onOpenUrl(portal.url) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(text = portal.title)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

// ---- 我的座位预约（只读）----

@Composable
private fun SeatStatusPill(status: String?, label: String?) {
    val text = label ?: status ?: return
    val (container, content) = when (status) {
        "CHECK_IN" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        "RESERVE" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        "AWAY" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        "MISS", "NO_STOP" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }
    BellPill(text = text, containerColor = container, contentColor = content)
}

@Composable
private fun SeatRecordRow(record: LibrarySeatRecord) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = listOfNotNull(record.location, record.seatLabel).joinToString(" · ")
                    .ifBlank { "未标注座位" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            SeatStatusPill(status = record.status, label = record.statusLabel)
        }
        val timeText = listOfNotNull(record.date, record.timeRange).joinToString(" ")
        if (timeText.isNotBlank()) {
            Text(
                text = timeText,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val extra = buildList {
            record.actualRange?.let { add("实际 $it") }
            record.awayRange?.let { add("暂离 $it") }
            record.receipt?.let { add("单号 $it") }
        }.joinToString(" · ")
        if (extra.isNotBlank()) {
            Text(
                text = extra,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SeatRecordListCard(
    title: String,
    items: List<LibrarySeatRecord>,
    emptyText: String,
) {
    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
            if (items.isEmpty()) {
                Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            } else {
                items.forEachIndexed { index, record ->
                    SeatRecordRow(record = record)
                    if (index < items.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SeatCurrentCard(record: LibrarySeatRecord?) {
    BellHeroSurface(shape = RoundedCornerShape(22.dp)) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "当前生效预约",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (record != null) {
                    SeatStatusPill(status = record.status, label = record.statusLabel)
                }
            }
            if (record == null) {
                Text(
                    text = "现在没有生效中的座位预约",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            } else {
                Text(
                    text = listOfNotNull(record.location, record.seatLabel).joinToString(" · ")
                        .ifBlank { "未标注座位" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                val timeText = listOfNotNull(record.date, record.timeRange).joinToString(" ")
                if (timeText.isNotBlank()) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                    )
                }
                val extra = buildList {
                    record.actualRange?.let { add("实际 $it") }
                    record.awayRange?.let { add("暂离 $it") }
                    record.receipt?.let { add("单号 $it") }
                }.joinToString(" · ")
                if (extra.isNotBlank()) {
                    Text(
                        text = extra,
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SeatRecentCard(records: List<LibrarySeatRecord>) {
    SeatRecordListCard(
        title = "最近预约",
        items = records,
        emptyText = "暂无最近预约，预约后会自动出现在这里",
    )
}

@Composable
private fun SeatHistoryCard(page: LibrarySeatRecordPage?) {
    SeatRecordListCard(
        title = if (page == null) "历史预约" else "历史预约（共 ${page.total} 条）",
        items = page?.items.orEmpty(),
        emptyText = "暂无历史预约，已结束的预约会归档到这里",
    )
}

@Composable
private fun SeatBreachCard(page: LibrarySeatBreachPage?) {
    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            Text(
                text = if (page == null) "违约记录" else "违约记录（共 ${page.total} 条）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
            val items = page?.items.orEmpty()
            if (items.isEmpty()) {
                Text(
                    text = "暂无违约记录，保持住",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            } else {
                items.forEachIndexed { index, item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = listOfNotNull(item.location, item.seatLabel).joinToString(" · ")
                                    .ifBlank { "未标注座位" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (item.expired == true) {
                                BellPill(
                                    text = "已过期",
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                        val timeText = listOfNotNull(item.date, item.timeRange).joinToString(" ")
                        if (timeText.isNotBlank()) {
                            Text(
                                text = timeText,
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        item.reason?.let { reason ->
                            Text(
                                text = "原因：$reason",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (index < items.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        )
                    }
                }
            }
        }
    }
}
