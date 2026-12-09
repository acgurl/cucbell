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
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.material3.TextButton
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
    onOpenWeb: (url: String, title: String) -> Unit = { _, _ -> },
    viewModel: LibraryViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val opacViewModel: OpacViewModel = viewModel()
    val opacState by opacViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            BellDetailTopBar(
                title = stringResource(R.string.campus_library_title),
                subtitle = state.updatedAt?.let { stringResource(R.string.ui_academic_001, Dates.formatLocalDateTime(it)) },
                onBack = onBack,
                actions = {
                    BellRefreshAction(
                        refreshing = state.refreshing,
                        contentDescription = stringResource(R.string.ui_library_001),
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
                            LibraryTab.NEWS to stringResource(R.string.ui_opac_046),
                            LibraryTab.SEATS to stringResource(R.string.ui_opac_047),
                            LibraryTab.DATABASES to stringResource(R.string.ui_opac_048),
                            LibraryTab.BOOKS to stringResource(R.string.ui_opac_001),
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
                                    title = stringResource(R.string.ui_library_005),
                                    subtitle = stringResource(R.string.ui_library_006),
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
                                    Text(stringResource(R.string.ui_library_007))
                                }
                            }
                        }
                    }
                } else if (state.activeTab == LibraryTab.DATABASES) {
                    item(key = "db_search") {
                        OutlinedTextField(
                            value = state.dbSearchQuery,
                            onValueChange = viewModel::updateDbSearch,
                            placeholder = { Text(stringResource(R.string.ui_library_008)) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (state.dbSearchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.updateDbSearch("") }) {
                                        Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.ui_academic_009))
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
                                    title = stringResource(R.string.ui_library_009),
                                    subtitle = stringResource(R.string.ui_library_010),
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
                } else if (state.activeTab == LibraryTab.BOOKS) {
                    opacItems(
                        state = opacState,
                        onQueryChange = opacViewModel::updateQuery,
                        onSearchTypeChange = opacViewModel::selectSearchType,
                        onSearch = opacViewModel::submitSearch,
                        onLoadMore = opacViewModel::loadMore,
                        onLoadBorrow = opacViewModel::loadBorrow,
                        onLoadHistory = opacViewModel::loadHistory,
                        onOpenDetail = opacViewModel::openDetail,
                        onClearStatus = opacViewModel::clearStatusMessage,
                    )
                } else {
                    item(key = "seat_board_tabs") {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            val boards = listOf(
                                SeatBoardTab.SEAT to stringResource(R.string.ui_library_047),
                                SeatBoardTab.SPACE to stringResource(R.string.ui_library_048),
                            )
                            boards.forEachIndexed { index, (board, label) ->
                                SegmentedButton(
                                    selected = state.seatBoardTab == board,
                                    onClick = { viewModel.selectSeatBoard(board) },
                                    shape = SegmentedButtonDefaults.itemShape(index = index, count = boards.size),
                                ) {
                                    Text(text = label, maxLines = 1)
                                }
                            }
                        }
                    }
                    item(key = "seat_reserve_entry") {
                        val (reserveUrl, reserveTitle) = if (state.seatBoardTab == SeatBoardTab.SPACE) {
                            CampusLinks.SPACE_RESERVE to stringResource(R.string.campus_space_reserve_title)
                        } else {
                            CampusLinks.SEAT_RESERVE to stringResource(R.string.campus_seat_reserve_title)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.campus_web_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { onOpenWeb(reserveUrl, reserveTitle) }) {
                                Text(
                                    text = if (state.seatBoardTab == SeatBoardTab.SPACE) {
                                        stringResource(R.string.campus_open_space_reserve)
                                    } else {
                                        stringResource(R.string.campus_open_seat_reserve)
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                    if (state.seatBoardTab == SeatBoardTab.SPACE) {
                        spaceItems(state = state)
                    } else when (val seatState = state.seatRecordsState) {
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
                                    title = stringResource(R.string.ui_library_011),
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
                                        Text(stringResource(R.string.ui_library_012))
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
                                            text = stringResource(R.string.ui_library_013, records.sectionErrors.joinToString("；")),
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

    opacState.detailRecCtrlId?.let { recCtrlId ->
        OpacBookDetailSheet(
            recCtrlId = recCtrlId,
            loadState = opacState,
            onDismiss = opacViewModel::closeDetail,
        )
    }

    if (opacState.verificationRequired) {
        OpacVerifyDialog(
            onVerified = opacViewModel::onVerified,
            onDismiss = opacViewModel::cancelVerification,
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
                    text = stringResource(R.string.ui_library_014),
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
                    text = stringResource(R.string.ui_library_015),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            } else {
                if (overview.seatAreas.isNotEmpty()) {
                    // 分区域余座比总量更有用：先看哪层还有座，再决定去不去
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        overview.seatAreas.take(6).forEach { area ->
                            BellPill(
                                text = stringResource(R.string.ui_library_072, area.freeSeats, area.name),
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                overview.occupancy?.let { occ ->
                    if (overview.occupancyEstimatedFromSeats) {
                        RatioProgressBlock(
                            label = stringResource(R.string.ui_library_016),
                            valueText = stringResource(R.string.ui_library_017, occ.current),
                            progress = occ.occupancyRate,
                        )
                    } else {
                        RatioProgressBlock(
                            label = stringResource(R.string.ui_library_018),
                            valueText = "${occ.current} / ${occ.total}",
                            progress = occ.occupancyRate,
                        )
                    }
                }
                overview.seats?.let { seats ->
                    RatioProgressBlock(
                        label = stringResource(R.string.ui_library_019, seats.remaining),
                        valueText = "${seats.current} / ${seats.total}",
                        progress = seats.occupancyRate,
                    )
                }
                if (overview.occupancy == null && overview.seats == null) {
                    Text(
                        text = stringResource(R.string.ui_library_020),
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

/** 座位页「空间」二级视图：可预约空间 + 我的空间预约 / 违约 / 黑名单。 */
private fun LazyListScope.spaceItems(state: LibraryViewModel.LibraryUiState) {
    when (val spaceState = state.spaceRecordsState) {
        is SpaceRecordsLoadState.Idle, is SpaceRecordsLoadState.Loading -> item(key = "space_loading") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        }

        is SpaceRecordsLoadState.Error -> item(key = "space_error") {
            BellCard {
                BellEmptyState(
                    icon = Icons.Default.EventSeat,
                    title = stringResource(R.string.ui_library_063),
                    subtitle = spaceState.message,
                )
            }
        }

        is SpaceRecordsLoadState.Loaded -> {
            when (val availability = state.spaceAvailabilityState) {
                is SpaceAvailabilityLoadState.Loaded -> item(key = "space_availability") {
                    SpaceAvailabilityCard(availability = availability.availability, errorText = null)
                }

                is SpaceAvailabilityLoadState.Error -> item(key = "space_availability") {
                    SpaceAvailabilityCard(availability = null, errorText = availability.message)
                }

                else -> Unit
            }
            item(key = "space_reservations") {
                SpaceReservationCard(page = spaceState.records.reservations)
            }
            item(key = "space_breach") {
                SpaceBreachCard(page = spaceState.records.breach)
            }
            item(key = "space_blacklist") {
                SpaceBlacklistCard(page = spaceState.records.blacklist)
            }
            if (spaceState.records.sectionErrors.isNotEmpty()) {
                item(key = "space_section_errors") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.ui_library_013,
                                spaceState.records.sectionErrors.joinToString("；"),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }
    }
}

