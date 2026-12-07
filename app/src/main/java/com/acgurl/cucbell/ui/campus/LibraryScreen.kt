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
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.EventSeat
import androidx.compose.material.icons.filled.LocalLibrary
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.acgurl.cucbell.ui.components.BellDetailTopBar
import com.acgurl.cucbell.ui.components.BellStatusBanner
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
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            BellDetailTopBar(
                title = stringResource(R.string.campus_library_title),
                subtitle = state.updatedAt?.let { "更新于 ${Dates.formatLocalDateTime(it)}" },
                onBack = onBack,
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
                        BellStatusBanner(
                            message = state.statusMessage.orEmpty(),
                            onDismiss = viewModel::clearStatusMessage,
                        )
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
internal fun LibraryOverviewHeroCard(overview: LibraryOverview?) {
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
internal fun RatioProgressBlock(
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

