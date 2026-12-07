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

@Composable
internal fun SeatStatusPill(status: String?, label: String?) {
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
internal fun SeatRecordRow(record: LibrarySeatRecord) {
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
                    .ifBlank { stringResource(R.string.ui_library_021) },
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
            record.actualRange?.let { add(stringResource(R.string.ui_library_022, it)) }
            record.awayRange?.let { add(stringResource(R.string.ui_library_023, it)) }
            record.receipt?.let { add(stringResource(R.string.ui_library_024, it)) }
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
internal fun SeatRecordListCard(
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
internal fun SeatCurrentCard(record: LibrarySeatRecord?) {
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
                    text = stringResource(R.string.ui_library_025),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (record != null) {
                    SeatStatusPill(status = record.status, label = record.statusLabel)
                }
            }
            if (record == null) {
                Text(
                    text = stringResource(R.string.ui_library_026),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            } else {
                Text(
                    text = listOfNotNull(record.location, record.seatLabel).joinToString(" · ")
                        .ifBlank { stringResource(R.string.ui_library_021) },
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
                    record.actualRange?.let { add(stringResource(R.string.ui_library_022, it)) }
                    record.awayRange?.let { add(stringResource(R.string.ui_library_023, it)) }
                    record.receipt?.let { add(stringResource(R.string.ui_library_024, it)) }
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
internal fun SeatRecentCard(records: List<LibrarySeatRecord>) {
    SeatRecordListCard(
        title = stringResource(R.string.ui_library_027),
        items = records,
        emptyText = stringResource(R.string.ui_library_028),
    )
}

@Composable
internal fun SeatHistoryCard(page: LibrarySeatRecordPage?) {
    SeatRecordListCard(
        title = if (page == null) stringResource(R.string.ui_library_029) else stringResource(R.string.ui_library_030, page.total),
        items = page?.items.orEmpty(),
        emptyText = stringResource(R.string.ui_library_031),
    )
}

@Composable
internal fun SeatBreachCard(page: LibrarySeatBreachPage?) {
    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            Text(
                text = if (page == null) stringResource(R.string.ui_library_032) else stringResource(R.string.ui_library_033, page.total),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
            val items = page?.items.orEmpty()
            if (items.isEmpty()) {
                Text(
                    text = stringResource(R.string.ui_library_034),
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
                                    .ifBlank { stringResource(R.string.ui_library_021) },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (item.expired == true) {
                                BellPill(
                                    text = stringResource(R.string.todos_filter_overdue),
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
                                text = stringResource(R.string.ui_library_035, reason),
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
