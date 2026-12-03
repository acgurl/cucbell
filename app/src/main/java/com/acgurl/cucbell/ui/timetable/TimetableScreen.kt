package com.acgurl.cucbell.ui.timetable

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.PeriodEntity
import com.acgurl.cucbell.util.Dates
import kotlin.math.abs

private val WEEKDAY_HEADERS = listOf("一", "二", "三", "四", "五", "六", "日")
private val SLOT_HEIGHT: Dp = 54.dp

/**
 * 周课表页（设计 §8.1 / M2）：
 * - 列 = 周一~周日，行 = 节次，当日列高亮；
 * - 调停补课标记（isAdjusted）、周次切换、课程详情 BottomSheet、调停补记录面板。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableScreen(
    modifier: Modifier = Modifier,
    viewModel: TimetableViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    var selectedEvent by remember { mutableStateOf<ClassEventEntity?>(null) }
    var showAdjustments by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(text = stringResource(R.string.timetable_title))
                        state.semester?.let { sem ->
                            Text(
                                text = "第 ${state.selectedWeek} 周" +
                                    if (state.selectedWeek == state.currentWeek) "（本周）" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::previousWeek, enabled = state.selectedWeek > 1) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = stringResource(R.string.timetable_prev_week),
                        )
                    }
                    IconButton(
                        onClick = viewModel::nextWeek,
                        enabled = state.selectedWeek < state.totalWeeks,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.timetable_next_week),
                        )
                    }
                    if (state.selectedWeek != state.currentWeek) {
                        IconButton(onClick = viewModel::backToCurrentWeek) {
                            Icon(
                                imageVector = Icons.Default.Today,
                                contentDescription = stringResource(R.string.timetable_back_current),
                            )
                        }
                    }
                    IconButton(onClick = { showAdjustments = true }) {
                        BadgedBox(
                            badge = {
                                if (state.adjustments.isNotEmpty()) {
                                    Badge { Text("${state.adjustments.size}") }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Default.SwapHoriz,
                                contentDescription = stringResource(R.string.timetable_adjustments),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        if (state.semester == null || state.periods.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.timetable_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val termStartDate = state.semester?.termStart?.let { Dates.parse(it) }
            val todayWeekday = Dates.weekdayOf(java.time.LocalDate.now())
            val isCurrentWeek = state.selectedWeek == state.currentWeek

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                // 星期表头行（周一 ~ 周日 + 日期）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(modifier = Modifier.width(34.dp))
                    for (day in 1..7) {
                        val isTodayCol = isCurrentWeek && day == todayWeekday
                        val dayDate = termStartDate?.let { Dates.dateOf(it, state.selectedWeek, day) }
                        val dayBg = if (isTodayCol) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                        val dayFg = if (isTodayCol) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 1.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(dayBg)
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = WEEKDAY_HEADERS[day - 1],
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isTodayCol) FontWeight.Bold else FontWeight.Medium,
                                color = dayFg,
                            )
                            if (dayDate != null) {
                                Text(
                                    text = "%02d/%02d".format(dayDate.monthValue, dayDate.dayOfMonth),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = dayFg.copy(alpha = 0.8f),
                                )
                            }
                        }
                    }
                }
                HorizontalDivider()

                // 网格正文（可竖向滚动）
                val periods = state.periods
                val maxPeriod = periods.maxOfOrNull { it.periodIndex } ?: 12
                val eventsByWeekday = remember(state.weekEvents) {
                    state.weekEvents.groupBy { it.weekday }
                }

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    // 左侧节次栏
                    Column(modifier = Modifier.width(34.dp)) {
                        for (period in periods) {
                            PeriodAxisCell(period = period)
                        }
                    }

                    // 7 天课表列
                    for (day in 1..7) {
                        val isTodayCol = isCurrentWeek && day == todayWeekday
                        val dayEvents = eventsByWeekday[day].orEmpty()
                        DayColumn(
                            maxPeriod = maxPeriod,
                            dayEvents = dayEvents,
                            isToday = isTodayCol,
                            onSelectEvent = { selectedEvent = it },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    selectedEvent?.let { ev ->
        ModalBottomSheet(onDismissRequest = { selectedEvent = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = ev.displayName,
                    style = MaterialTheme.typography.titleLarge,
                )
                if (ev.isAdjusted) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "含调停补课变更",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                Text(
                    text = "日期：${ev.date}（第 ${ev.weekNo} 周 周${WEEKDAY_HEADERS.getOrNull(ev.weekday - 1) ?: ev.weekday}）",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "时间：第 ${ev.startPeriod}-${ev.endPeriod} 节（${ev.startTime} ~ ${ev.endTime}）",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "地点：${ev.room?.takeIf { it.isNotBlank() } ?: "未排教室"}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "教师：${ev.teacher?.takeIf { it.isNotBlank() } ?: "未标注"}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showAdjustments) {
        ModalBottomSheet(onDismissRequest = { showAdjustments = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "调停补课记录（${state.adjustments.size}）",
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (state.adjustments.isEmpty()) {
                    Text(
                        text = "本学期暂无调停补记录",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 24.dp),
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            items = state.adjustments,
                            key = { it.wid },
                            contentType = { "adjustment" },
                        ) { adj ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = "[${adj.typeLabel}] ${adj.courseName}",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = "原安排：${adj.fromSummary}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Text(
                                        text = "新安排：${adj.toSummary}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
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

@Composable
private fun PeriodAxisCell(period: PeriodEntity) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(SLOT_HEIGHT),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "${period.periodIndex}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = period.startTime,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun DayColumn(
    maxPeriod: Int,
    dayEvents: List<ClassEventEntity>,
    isToday: Boolean,
    onSelectEvent: (ClassEventEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val totalHeight = SLOT_HEIGHT * maxPeriod
    val colBg = if (isToday) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.05f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    Box(
        modifier = modifier
            .height(totalHeight)
            .padding(horizontal = 1.dp)
            .background(colBg),
    ) {
        val coveredPeriods = HashSet<Int>()
        for (ev in dayEvents) {
            val start = ev.startPeriod.coerceIn(1, maxPeriod)
            val end = ev.endPeriod.coerceIn(start, maxPeriod)
            // 简单冲突防御：如同一节次已有其他重叠课，错开一点透明度或跳过叠层避免完全遮死
            val span = (end - start + 1).coerceAtLeast(1)
            val topOffset = SLOT_HEIGHT * (start - 1)
            val blockHeight = SLOT_HEIGHT * span - 2.dp
            val overlapShift = if ((start..end).any { it in coveredPeriods }) 3.dp else 0.dp
            (start..end).forEach { coveredPeriods.add(it) }

            val paletteIndex = abs((ev.courseCode ?: ev.courseName).hashCode()) % 3
            val (bg, fg) = when (paletteIndex) {
                0 -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                1 -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                else -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topOffset + 1.dp + overlapShift, start = overlapShift, end = 1.dp)
                    .height(blockHeight.coerceAtLeast(48.dp))
                    .clip(RoundedCornerShape(8.dp))
                    .background(bg)
                    .border(
                        width = if (ev.isAdjusted) 1.dp else 0.dp,
                        color = if (ev.isAdjusted) MaterialTheme.colorScheme.tertiary else bg,
                        shape = RoundedCornerShape(8.dp),
                    )
                    .clickable { onSelectEvent(ev) }
                    .semantics { contentDescription = "${ev.displayName} ${ev.room.orEmpty()}" }
                    .padding(4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = (if (ev.isAdjusted) "[调]" else "") + ev.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = fg,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                val room = ev.room?.takeIf { it.isNotBlank() }
                if (room != null) {
                    Text(
                        text = room,
                        style = MaterialTheme.typography.labelSmall,
                        color = fg.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Start,
                    )
                }
            }
        }
    }
}
