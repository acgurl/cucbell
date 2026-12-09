package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.components.BellRenewBanner
import com.acgurl.cucbell.ui.components.BellDetailTopBar
import com.acgurl.cucbell.ui.components.BellStatusBanner
import com.acgurl.cucbell.parsing.ClassroomItem
import com.acgurl.cucbell.parsing.ClassroomSlotStatus
import com.acgurl.cucbell.parsing.ClassroomTimeSlot
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.tabular

/**
 * 空闲教室查询详情页：日期选择 + 教学楼芯片 + 时段过滤 + 仅看空闲开关 + 时段矩阵卡片。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClassroomsScreen(
    onBack: () -> Unit,
    onNeedsRenew: () -> Unit,
    onOpenWeb: (url: String, title: String) -> Unit = { _, _ -> },
    viewModel: ClassroomsViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val timeSlots = state.calendar?.timeSlots.orEmpty()
    val listState = rememberLazyListState()

    LaunchedEffect(state.statusMessage) {
        if (!state.statusMessage.isNullOrBlank()) {
            listState.scrollToItem(0)
        }
    }
    // 预约页标题要在点击回调外取到资源，回调里不能调用 stringResource
    val reserveTitle = stringResource(R.string.campus_classroom_reserve_title)

    Scaffold(
        topBar = {
            BellDetailTopBar(
                title = stringResource(R.string.campus_classrooms_title),
                subtitle = listOfNotNull(
                    state.buildings.firstOrNull { it.id == state.selectedBuildingId }?.name,
                    state.selectedDate,
                ).joinToString(" · ").ifBlank { null },
                onBack = onBack,
                actions = {
                    // 教室借用必须在学校页面提交，这里只带着登录会话打开发起页
                    TextButton(
                        onClick = {
                            onOpenWeb(CampusLinks.CLASSROOM_RESERVE, reserveTitle)
                        },
                    ) {
                        Text(stringResource(R.string.campus_open_classroom_reserve))
                    }
                    BellRefreshAction(
                        refreshing = state.loading,
                        contentDescription = stringResource(R.string.ui_classrooms_001),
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
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.casNeedsRenew) {
                    item(key = "renew_banner") {
                        BellRenewBanner(onRenew = onNeedsRenew)
                    }
                }

                if (!state.statusMessage.isNullOrBlank()) {
                    item(key = "status_msg") {
                        BellStatusBanner(
                            message = state.statusMessage.orEmpty(),
                            onDismiss = viewModel::clearStatusMessage,
                        )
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
                                    label = { Text(stringResource(R.string.ui_classrooms_002)) },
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
                            state.freeOnly -> stringResource(R.string.ui_classrooms_003, state.filteredRooms.size, cal.rooms.size)
                            else -> stringResource(R.string.ui_classrooms_004, state.filteredRooms.size)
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
                                text = stringResource(R.string.ui_classrooms_005),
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
                            state.loading -> stringResource(R.string.ui_classrooms_006) to stringResource(R.string.ui_classrooms_007)
                            state.buildings.isEmpty() ->
                                stringResource(R.string.ui_classrooms_008) to stringResource(R.string.ui_classrooms_009)
                            state.freeOnly && state.isPastBookingCutoff ->
                                stringResource(R.string.ui_classrooms_010) to stringResource(R.string.ui_classrooms_011)
                            else ->
                                stringResource(R.string.ui_classrooms_012) to if (state.freeOnly) {
                                    stringResource(R.string.ui_classrooms_013)
                                } else {
                                    stringResource(R.string.ui_classrooms_014)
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
                            modifier = Modifier.bellEntrance(index = 1, key = "room_${room.id}"),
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
    modifier: Modifier = Modifier,
) {
    val freeCount = room.freeSlotCount()
    BellCard(modifier = modifier) {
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
                        text = stringResource(R.string.ui_classrooms_015, seats),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BellPill(
                    text = if (freeCount > 0) stringResource(R.string.ui_classrooms_016, freeCount) else stringResource(R.string.ui_classrooms_017),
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
