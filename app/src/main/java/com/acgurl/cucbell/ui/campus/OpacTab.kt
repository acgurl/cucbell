package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.OpacBookDetail
import com.acgurl.cucbell.parsing.OpacBookSummary
import com.acgurl.cucbell.parsing.OpacBorrowTrendPoint
import com.acgurl.cucbell.parsing.OpacBorrowItem
import com.acgurl.cucbell.parsing.OpacNormalizer
import com.acgurl.cucbell.parsing.OpacHolding
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellStatusBanner
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.tabular

/**
 * 智慧图书馆「馆藏」分段：检索纸本馆藏、查看馆藏明细与我的借阅。
 *
 * 以 LazyListScope 扩展接入 LibraryScreen 的同一个 LazyColumn，避免嵌套滚动。
 */
@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.opacItems(
    state: OpacViewModel.OpacUiState,
    onQueryChange: (String) -> Unit,
    onSearchTypeChange: (OpacSearchType) -> Unit,
    onSearch: () -> Unit,
    onLoadMore: () -> Unit,
    onLoadBorrow: () -> Unit,
    onLoadHistory: () -> Unit,
    onOpenDetail: (String, String?) -> Unit,
    onClearStatus: () -> Unit,
) {
    state.statusMessage?.let { message ->
        item(key = "opac_status") {
            BellStatusBanner(
                message = message,
                onDismiss = onClearStatus,
            )
        }
    }

    item(key = "opac_search") {
        OpacSearchCard(
            state = state,
            onQueryChange = onQueryChange,
            onSearchTypeChange = onSearchTypeChange,
            onSearch = onSearch,
        )
    }

    item(key = "opac_borrow") {
        OpacBorrowCard(
            state = state,
            onLoadBorrow = onLoadBorrow,
        )
    }

    item(key = "opac_history") {
        OpacHistoryCard(
            state = state,
            onLoadHistory = onLoadHistory,
        )
    }

    val result = state.result
    if (result != null) {
        item(key = "opac_result_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.ui_opac_014, result.total),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.ui_opac_035, result.page, result.totalPages),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (result.items.isEmpty()) {
            item(key = "opac_empty") {
                BellCard {
                    BellEmptyState(
                        icon = Icons.Default.Search,
                        title = stringResource(R.string.ui_opac_012),
                        subtitle = stringResource(R.string.ui_opac_013),
                    )
                }
            }
        } else {
            items(
                count = result.items.size,
                key = { index -> "opac_${result.items[index].recCtrlId}" },
            ) { index ->
                val book = result.items[index]
                OpacBookRow(
                    book = book,
                    onClick = { onOpenDetail(book.recCtrlId, book.title) },
                    modifier = Modifier.bellEntrance(index = index, key = "opac_${book.recCtrlId}"),
                )
            }
            if (result.page < result.totalPages) {
                item(key = "opac_load_more") {
                    OutlinedButton(
                        onClick = onLoadMore,
                        enabled = !state.loadingMore,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        if (state.loadingMore) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.ui_opac_016))
                    }
                }
            }
        }
    } else if (state.searching) {
        item(key = "opac_loading") {
            BellCard {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
        }
    } else {
        item(key = "opac_intro") {
            BellCard {
                BellEmptyState(
                    icon = Icons.AutoMirrored.Filled.MenuBook,
                    title = stringResource(R.string.ui_opac_002),
                    subtitle = stringResource(R.string.ui_opac_010),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpacSearchCard(
    state: OpacViewModel.OpacUiState,
    onQueryChange: (String) -> Unit,
    onSearchTypeChange: (OpacSearchType) -> Unit,
    onSearch: () -> Unit,
) {
    BellCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.LocalLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.ui_opac_002),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.ui_opac_003),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                placeholder = { Text(stringResource(R.string.ui_opac_004)) },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null)
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OpacSearchType.entries.forEach { type ->
                    FilterChip(
                        selected = state.searchType == type,
                        onClick = { onSearchTypeChange(type) },
                        label = { Text(opacSearchTypeLabel(type)) },
                    )
                }
            }

            Button(
                onClick = onSearch,
                enabled = state.query.isNotBlank() && !state.searching,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                if (state.searching) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.ui_opac_009))
            }

            if (state.searching) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun OpacBorrowCard(
    state: OpacViewModel.OpacUiState,
    onLoadBorrow: () -> Unit,
) {
    BellCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.ui_opac_019),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = when {
                            state.borrowLoading -> stringResource(R.string.ui_opac_026)
                            state.borrowLoaded && state.borrow?.items?.isEmpty() == true ->
                                stringResource(R.string.ui_opac_022)
                            state.borrowLoaded -> stringResource(
                                R.string.ui_opac_020,
                            ) + (state.borrow?.let { " · ${it.total}" } ?: "")
                            else -> stringResource(R.string.ui_opac_020)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.borrowLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else if (!state.borrowLoaded) {
                    OutlinedButton(
                        onClick = onLoadBorrow,
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                    ) {
                        Text(stringResource(R.string.ui_opac_021))
                    }
                } else {
                    TextButton(onClick = onLoadBorrow) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.ui_opac_049))
                    }
                }
            }

            state.borrowError?.let { error ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            val items = OpacNormalizer.sortBorrowItems(state.borrow?.items.orEmpty())
            if (items.isNotEmpty()) {
                items.forEachIndexed { index, item ->
                    OpacBorrowRow(item)
                    if (index < items.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun OpacHistoryCard(
    state: OpacViewModel.OpacUiState,
    onLoadHistory: () -> Unit,
) {
    BellCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.opac_history_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = when {
                            state.historyLoading -> stringResource(R.string.opac_history_loading)
                            state.historyLoaded && state.history?.items?.isEmpty() == true ->
                                stringResource(R.string.opac_history_empty)
                            state.historyLoaded -> stringResource(
                                R.string.opac_history_count,
                                state.history?.total ?: 0,
                            )
                            else -> stringResource(R.string.opac_history_subtitle)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.historyLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else if (!state.historyLoaded) {
                    OutlinedButton(
                        onClick = onLoadHistory,
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                    ) {
                        Text(stringResource(R.string.opac_history_load))
                    }
                } else {
                    TextButton(onClick = onLoadHistory) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.opac_history_refresh))
                    }
                }
            }

            state.historyError?.let { error ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            val items = state.history?.items.orEmpty()
            if (items.isNotEmpty()) {
                items.forEachIndexed { index, item ->
                    OpacBorrowRow(item)
                    if (index < items.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun OpacBorrowRow(item: OpacBorrowItem) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (item.overdue) {
                BellPill(
                    text = stringResource(R.string.ui_opac_024),
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
            } else if (item.dueDate != null) {
                BellPill(
                    text = stringResource(R.string.ui_opac_023, item.dueDate),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val meta = listOfNotNull(item.department, item.callNumber, item.status).joinToString(" · ")
        if (meta.isNotBlank()) {
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun OpacBookRow(
    book: OpacBookSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(onClick = onClick, modifier = modifier) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                book.authors,
                book.publisher,
                book.publishDate,
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BellPill(
                    text = stringResource(R.string.ui_opac_015, book.holdingCount, book.availableCount),
                    containerColor = if (book.available) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = if (book.available) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                book.isbn?.let { isbn ->
                    Text(
                        text = isbn,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OpacBookDetailSheet(
    recCtrlId: String,
    loadState: OpacViewModel.OpacUiState,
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
            val title = loadState.detail?.title ?: loadState.detailTitle ?: recCtrlId
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            if (loadState.detailLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            loadState.detailError?.let { error ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            loadState.detail?.let { detail ->
                OpacDetailBody(detail)
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun OpacDetailBody(detail: OpacBookDetail) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BellPill(
            text = stringResource(R.string.ui_opac_015, detail.holdings.size, detail.availableCount),
            containerColor = if (detail.availableCount > 0) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = if (detail.availableCount > 0) {
                MaterialTheme.colorScheme.onTertiaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        if (detail.borrowCount != null || detail.collectCount != null) {
            BellPill(
                text = stringResource(
                    R.string.ui_opac_045,
                    detail.borrowCount ?: 0,
                    detail.collectCount ?: 0,
                ),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (detail.metadata.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            detail.metadata.forEach { meta ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = meta.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(84.dp),
                    )
                    Text(
                        text = meta.value,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    detail.summary?.let { summary ->
        Text(
            text = summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }

    if (detail.borrowTrend.isNotEmpty()) {
        Text(
            text = stringResource(R.string.opac_borrow_trend_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp),
        )
        val points = detail.borrowTrend.take(6)
        val maxCount = points.maxOf { it.count }.coerceAtLeast(1)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            points.forEach { point ->
                OpacBorrowTrendBar(point = point, maxCount = maxCount)
            }
        }
    }

    Text(
        text = stringResource(R.string.ui_opac_017),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp),
    )
    if (detail.holdings.isEmpty()) {
        Text(
            text = stringResource(R.string.ui_opac_018),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            detail.holdings.forEachIndexed { index, holding ->
                OpacHoldingRow(holding)
                if (index < detail.holdings.lastIndex) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )
                }
            }
        }
    }
}

/**
 * 年度借阅趋势单行：单系列横向条形，条形长度编码次数，年份与次数用文本色直接标注；
 * 单系列不需要图例，轨道使用低对比容器色。
 */
@Composable
private fun OpacBorrowTrendBar(point: OpacBorrowTrendPoint, maxCount: Int) {
    val fraction = (point.count.toFloat() / maxCount.toFloat()).coerceIn(0f, 1f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = point.year,
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.width(52.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(5.dp))
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
        Text(
            text = point.count.toString(),
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(40.dp),
        )
    }
}

@Composable
private fun OpacHoldingRow(holding: OpacHolding) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = holding.department ?: holding.branch.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            val meta = listOfNotNull(
                holding.callNumber?.let { stringResource(R.string.ui_opac_044, it) },
                holding.barcode?.let { stringResource(R.string.ui_opac_043, it) },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val status = holding.status
        if (status != null) {
            BellPill(
                text = status,
                containerColor = if (holding.available) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = if (holding.available) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun opacSearchTypeLabel(type: OpacSearchType): String = when (type) {
    OpacSearchType.ALL -> stringResource(R.string.ui_opac_005)
    OpacSearchType.TITLE -> stringResource(R.string.ui_opac_006)
    OpacSearchType.AUTHOR -> stringResource(R.string.ui_opac_007)
    OpacSearchType.ISBN -> stringResource(R.string.ui_opac_008)
}