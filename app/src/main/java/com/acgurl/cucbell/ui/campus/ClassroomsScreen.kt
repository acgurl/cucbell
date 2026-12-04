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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.ClassroomItem
import com.acgurl.cucbell.parsing.ClassroomSlotStatus
import com.acgurl.cucbell.parsing.ClassroomTimeSlot
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.tabular

/**
 * 空闲教室查询详情页：日期选择 + 教学楼芯片 + 时段过滤 + 仅看空闲开关 + 时段矩阵卡片。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClassroomsScreen(
    onBack: () -> Unit,
    onNeedsRenew: () -> Unit,
    viewModel: ClassroomsViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val timeSlots = state.calendar?.timeSlots.orEmpty()
    val listState = rememberLazyListState()

    LaunchedEffect(state.statusMessage) {
        if (!state.statusMessage.isNullOrBlank()) {
            listState.scrollToItem(0)
        }
    }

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
                            text = stringResource(R.string.campus_classrooms_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        val buildingName = state.buildings
                            .firstOrNull { it.id == state.selectedBuildingId }
                            ?.name
                        val subtitle = listOfNotNull(buildingName, state.selectedDate)
                            .joinToString(" · ")
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = viewModel::refresh,
                        enabled = !state.loading,
                    ) {
                        if (state.loading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(imageVector = Icons.Default.Refresh, contentDescription = "刷新空闲教室")
                        }
                    }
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
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.casNeedsRenew) {
                    item(key = "renew_banner") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(imageVector = Icons.Default.Warning, contentDescription = null)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.home_renew_banner),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = onNeedsRenew,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text(text = stringResource(R.string.home_renew_action), fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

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

                // 日期选择（7 天，应对周末/提前预约截止）
                item(key = "date_chips") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.dateOptions, key = { it.first }) { (date, label) ->
                            FilterChip(
                                selected = state.selectedDate == date,
                                onClick = { viewModel.selectDate(date) },
                                label = { Text(label) },
                            )
                        }
                    }
                }

                // 教学楼列表
                if (state.buildings.isNotEmpty()) {
                    item(key = "building_chips") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.buildings, key = { it.id }) { b ->
                                FilterChip(
                                    selected = b.id == state.selectedBuildingId,
                                    onClick = { viewModel.selectBuilding(b.id) },
                                    label = { Text(b.name) },
                                )
                            }
                        }
                    }
                }

                // 时段筛选项
                if (timeSlots.isNotEmpty()) {
                    item(key = "timeslot_chips") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item(key = "slot_all") {
                                FilterChip(
                                    selected = state.selectedTimeSlotId == null,
                                    onClick = { viewModel.selectTimeSlot(null) },
                                    label = { Text("全部时段") },
                                )
                            }
                            items(timeSlots, key = { it.id }) { slot ->
                                FilterChip(
                                    selected = state.selectedTimeSlotId == slot.id,
                                    onClick = { viewModel.selectTimeSlot(slot.id) },
                                    label = {
                                        Text(
                                            text = slot.label,
                                            style = MaterialTheme.typography.labelMedium.tabular(),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                // 数量摘要 + 仅看空闲开关
                item(key = "summary_and_toggle") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val cal = state.calendar
                        val summaryText = when {
                            cal == null -> ""
                            state.freeOnly -> "${state.filteredRooms.size} / ${cal.rooms.size} 间可借"
                            else -> "共 ${state.filteredRooms.size} 间教室"
                        }
                        Text(
                            text = summaryText,
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "仅看空闲",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Switch(
                                checked = state.freeOnly,
                                onCheckedChange = { viewModel.toggleFreeOnly() },
                            )
                        }
                    }
                }

                if (state.filteredRooms.isEmpty()) {
                    item(key = "empty_rooms") {
                        val (emptyTitle, emptySubtitle) = when {
                            state.loading -> "正在查询教室状态…" to "请稍候"
                            state.buildings.isEmpty() ->
                                "暂未获取到教学楼列表" to "可检查网络连接或下拉刷新重试"
                            state.freeOnly && state.isPastBookingCutoff ->
                                "当日已过预约截止时间" to "教室借用需提前预约，可切换至后续日期查看，或关闭「仅看空闲」"
                            else ->
                                "暂无符合条件的教室" to if (state.freeOnly) {
                                    "可尝试关闭「仅看空闲」或切换时段/教学楼"
                                } else {
                                    "下拉刷新重试"
                                }
                        }
                        BellCard {
                            BellEmptyState(
                                icon = Icons.Default.MeetingRoom,
                                title = emptyTitle,
                                subtitle = emptySubtitle,
                            )
                        }
                    }
                } else {
                    items(state.filteredRooms, key = { it.id }) { room ->
                        ClassroomRowCard(
                            room = room,
                            timeSlots = timeSlots,
                            highlightedSlotId = state.selectedTimeSlotId,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClassroomRowCard(
    room: ClassroomItem,
    timeSlots: List<ClassroomTimeSlot>,
    highlightedSlotId: String?,
) {
    val freeCount = room.freeSlotCount()
    BellCard {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = room.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                room.seats?.let { seats ->
                    BellPill(
                        text = "${seats} 座",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BellPill(
                    text = if (freeCount > 0) "$freeCount 个可借" else "暂无可借",
                    containerColor = if (freeCount > 0) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = if (freeCount > 0) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            if (timeSlots.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (slot in timeSlots) {
                        val status = room.statusFor(slot.id)
                        val isFree = status == ClassroomSlotStatus.FREE
                        val isSelectedSlot = slot.id == highlightedSlotId
                        val container = when {
                            isFree && isSelectedSlot -> MaterialTheme.colorScheme.primary
                            isFree -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                        val content = when {
                            isFree && isSelectedSlot -> MaterialTheme.colorScheme.onPrimary
                            isFree -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        }
                        Surface(
                            color = container,
                            contentColor = content,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 26.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = if (isFree) slot.label else "${slot.label} · ${status.label}",
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    fontWeight = if (isFree) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
