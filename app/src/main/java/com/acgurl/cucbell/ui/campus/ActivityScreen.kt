package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LocalActivity
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.ActivityRegistrationFilter
import com.acgurl.cucbell.ui.components.BellDetailTopBar
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellRenewBanner
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.bellEntrance

/**
 * 校园活动全页：发现（搜索、分类、推荐、分页）与我的（报名、想看、票券）。
 * 只读展示；报名与签到通过应用内官方网页完成。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(
    onBack: () -> Unit,
    onOpenWeb: (Long) -> Unit,
    onOpenBrowser: (String) -> Unit,
    onNeedsRenew: () -> Unit,
    viewModel: ActivityViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val stats = state.home?.stats

    Scaffold(
        topBar = {
            BellDetailTopBar(
                title = stringResource(R.string.activity_title),
                subtitle = stats?.takeIf {
                    it.myRegistrations != null || it.myWaitlist != null
                }?.let {
                    stringResource(
                        R.string.activity_subtitle_stats,
                        it.myRegistrations ?: 0,
                        it.myWaitlist ?: 0,
                    )
                },
                onBack = onBack,
                actions = {
                    BellRefreshAction(
                        refreshing = state.loading,
                        contentDescription = stringResource(R.string.activity_refresh),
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.casNeedsRenew) {
                    item(key = "activity_renew") {
                        BellRenewBanner(onRenew = onNeedsRenew)
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    item(key = "activity_error") {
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

                item(key = "activity_segments") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bellEntrance(index = 0, key = "activity_segments"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = state.section == ActivitySection.DISCOVER,
                            onClick = { viewModel.selectSection(ActivitySection.DISCOVER) },
                            label = { Text(stringResource(R.string.activity_tab_discover)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Explore,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                )
                            },
                        )
                        FilterChip(
                            selected = state.section == ActivitySection.MINE,
                            onClick = { viewModel.selectSection(ActivitySection.MINE) },
                            label = { Text(stringResource(R.string.activity_tab_mine)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                )
                            },
                        )
                    }
                }

                if (state.section == ActivitySection.DISCOVER) {
                    item(key = "activity_search") {
                        OutlinedTextField(
                            value = state.query,
                            onValueChange = viewModel::updateQuery,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text(stringResource(R.string.activity_search_hint)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                )
                            },
                            trailingIcon = {
                                if (state.query.isNotEmpty()) {
                                    IconButton(onClick = viewModel::clearQuery) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.activity_search_clear),
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                        )
                    }

                    if (state.categories.isNotEmpty()) {
                        item(key = "activity_categories") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item(key = "activity_category_all") {
                                    FilterChip(
                                        selected = state.selectedCategoryId == null,
                                        onClick = { viewModel.selectCategory(null) },
                                        label = { Text(stringResource(R.string.activity_category_all)) },
                                    )
                                }
                                items(state.categories, key = { it.id ?: it.code ?: it.name.orEmpty() }) { category ->
                                    FilterChip(
                                        selected = state.selectedCategoryId == category.id,
                                        onClick = { viewModel.selectCategory(category.id) },
                                        label = {
                                            Text(
                                                text = category.name ?: stringResource(R.string.activity_category_all),
                                                maxLines = 1,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (!state.hasFilters) {
                        val featured = state.home?.featured.orEmpty()
                        if (featured.isNotEmpty()) {
                            item(key = "activity_featured_header") {
                                BellSectionHeader(title = stringResource(R.string.activity_featured))
                            }
                            item(key = "activity_featured_row") {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(featured, key = { "featured_${it.id ?: it.title}" }) { item ->
                                        ActivityFeaturedCard(
                                            item = item,
                                            onClick = { viewModel.openDetail(item) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "activity_list_header") {
                        BellSectionHeader(
                            title = stringResource(R.string.activity_list_title),
                            count = state.total.takeIf { it > 0 },
                        )
                    }

                    if (state.activities.isEmpty() && !state.loading) {
                        item(key = "activity_empty") {
                            BellEmptyState(
                                icon = Icons.Default.EventAvailable,
                                title = stringResource(R.string.activity_empty),
                                subtitle = stringResource(R.string.activity_empty_hint),
                            )
                        }
                    }

                    items(state.activities, key = { "activity_${it.id ?: it.title.hashCode()}" }) { item ->
                        ActivitySummaryCard(
                            item = item,
                            onClick = { viewModel.openDetail(item) },
                        )
                    }

                    if (state.loadingMore) {
                        item(key = "activity_loading_more") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = stringResource(R.string.activity_loading_more),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else if (state.page < state.totalPages) {
                        item(key = "activity_load_more") {
                            TextButton(
                                onClick = viewModel::loadMore,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                            ) {
                                Text(stringResource(R.string.activity_load_more))
                            }
                        }
                    }
                } else {
                    item(key = "activity_mine_sections") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = state.mineSection == ActivityMineSection.REGISTRATIONS,
                                onClick = { viewModel.selectMineSection(ActivityMineSection.REGISTRATIONS) },
                                label = { Text(stringResource(R.string.activity_mine_registrations)) },
                            )
                            FilterChip(
                                selected = state.mineSection == ActivityMineSection.FAVORITES,
                                onClick = { viewModel.selectMineSection(ActivityMineSection.FAVORITES) },
                                label = { Text(stringResource(R.string.activity_mine_favorites)) },
                            )
                            FilterChip(
                                selected = state.mineSection == ActivityMineSection.TICKETS,
                                onClick = { viewModel.selectMineSection(ActivityMineSection.TICKETS) },
                                label = { Text(stringResource(R.string.activity_mine_tickets)) },
                            )
                        }
                    }

                    if (state.mineLoading) {
                        item(key = "activity_mine_loading") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 28.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                            }
                        }
                    }

                    when (state.mineSection) {
                        ActivityMineSection.REGISTRATIONS -> {
                            item(key = "activity_registration_filters") {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    item(key = "reg_filter_all") {
                                        registrationFilterChip(
                                            selected = state.registrationFilter == ActivityRegistrationFilter.ALL,
                                            label = stringResource(R.string.activity_filter_all),
                                            onClick = {
                                                viewModel.selectRegistrationFilter(ActivityRegistrationFilter.ALL)
                                            },
                                        )
                                    }
                                    item(key = "reg_filter_registered") {
                                        registrationFilterChip(
                                            selected = state.registrationFilter == ActivityRegistrationFilter.REGISTERED,
                                            label = stringResource(R.string.activity_filter_registered),
                                            onClick = {
                                                viewModel.selectRegistrationFilter(ActivityRegistrationFilter.REGISTERED)
                                            },
                                        )
                                    }
                                    item(key = "reg_filter_waitlist") {
                                        registrationFilterChip(
                                            selected = state.registrationFilter == ActivityRegistrationFilter.WAITLIST,
                                            label = stringResource(R.string.activity_filter_waitlist),
                                            onClick = {
                                                viewModel.selectRegistrationFilter(ActivityRegistrationFilter.WAITLIST)
                                            },
                                        )
                                    }
                                    item(key = "reg_filter_completed") {
                                        registrationFilterChip(
                                            selected = state.registrationFilter == ActivityRegistrationFilter.COMPLETED,
                                            label = stringResource(R.string.activity_filter_completed),
                                            onClick = {
                                                viewModel.selectRegistrationFilter(ActivityRegistrationFilter.COMPLETED)
                                            },
                                        )
                                    }
                                }
                            }
                            val registrations = state.filteredRegistrations
                            if (registrations.isEmpty() && !state.mineLoading) {
                                item(key = "activity_registrations_empty") {
                                    BellEmptyState(
                                        icon = Icons.Default.LocalActivity,
                                        title = stringResource(R.string.activity_mine_empty),
                                        subtitle = stringResource(R.string.activity_mine_empty_hint),
                                    )
                                }
                            }
                            items(registrations, key = { "registration_${it.id ?: it.activityId}" }) { item ->
                                ActivityRegistrationCard(
                                    item = item,
                                    onClick = { viewModel.openDetail(item.asSummary()) },
                                )
                            }
                        }
                        ActivityMineSection.FAVORITES -> {
                            if (state.favorites.isEmpty() && !state.mineLoading) {
                                item(key = "activity_favorites_empty") {
                                    BellEmptyState(
                                        icon = Icons.Default.FavoriteBorder,
                                        title = stringResource(R.string.activity_favorites_empty),
                                    )
                                }
                            }
                            items(state.favorites, key = { "favorite_${it.id}" }) { item ->
                                ActivityFavoriteCard(
                                    item = item,
                                    onClick = { viewModel.openDetail(item.asSummary()) },
                                )
                            }
                        }
                        ActivityMineSection.TICKETS -> {
                            if (state.tickets.isEmpty() && !state.mineLoading) {
                                item(key = "activity_tickets_empty") {
                                    BellEmptyState(
                                        icon = Icons.Default.Star,
                                        title = stringResource(R.string.activity_tickets_empty),
                                    )
                                }
                            }
                            items(state.tickets, key = { "ticket_${it.id ?: it.ticketNo}" }) { item ->
                                ActivityTicketCard(
                                    item = item,
                                    onClick = {
                                        item.asSummary().takeIf { summary -> summary.id != null }
                                            ?.let(viewModel::openDetail)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    state.selectedActivity?.let { item ->
        ActivityDetailSheet(
            item = item,
            loadState = state.detailLoadState,
            onDismiss = viewModel::closeDetail,
            onRefreshDetail = viewModel::refreshDetail,
            onOpenWeb = { item.id?.let(onOpenWeb) },
            onOpenBrowser = { viewModel.webUrl(item.id)?.let(onOpenBrowser) },
        )
    }
}

@Composable
private fun registrationFilterChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text = label, maxLines = 1) },
    )
}