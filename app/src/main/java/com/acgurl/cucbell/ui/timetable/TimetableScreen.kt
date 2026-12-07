package com.acgurl.cucbell.ui.timetable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.PeriodEntity
import com.acgurl.cucbell.parsing.UnscheduledCourse
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellMetaRow
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.ui.theme.courseBlockTone
import com.acgurl.cucbell.util.Dates
import java.time.LocalDate

private val WEEKDAY_HEADERS = listOf("一", "二", "三", "四", "五", "六", "日")
private val SLOT_HEIGHT: Dp = 56.dp
private val AXIS_WIDTH: Dp = 38.dp

/**
 * 周课表页（视觉层级重构版）：
 * - TopAppBar 支持点击周次弹出快速选周面板 + 起止日期副标题；
 * - 表头月份角落 + 今日圆形实心胶囊高亮；
 * - 8 色低饱和课程块 + 左侧色条强调 + 午休/晚间分界线 + 结构化详情弹层。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableScreen(
    onOpenExams: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: TimetableViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedEvent by remember { mutableStateOf<ClassEventEntity?>(null) }
    var showAdjustments by remember { mutableStateOf(false) }
    var showWeekPicker by remember { mutableStateOf(false) }

    val termStartDate = remember(state.semester?.termStart) {
        state.semester?.termStart?.let { Dates.parse(it) }
    }
    val weekStartDate = termStartDate?.let { Dates.dateOf(it, state.selectedWeek, 1) }
    val weekEndDate = termStartDate?.let { Dates.dateOf(it, state.selectedWeek, 7) }
    val dateRangeSubtitle = if (weekStartDate != null && weekEndDate != null) {
        "%02d/%02d – %02d/%02d".format(
            weekStartDate.monthValue,
            weekStartDate.dayOfMonth,
            weekEndDate.monthValue,
            weekEndDate.dayOfMonth,
        )
    } else {
        state.semester?.name ?: stringResource(R.string.timetable_title)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    if (state.semester == null) {
                        Text(
                            text = stringResource(R.string.timetable_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showWeekPicker = true }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "第 ${state.selectedWeek} 周",
                                    style = MaterialTheme.typography.titleLarge.tabular(),
                                )
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = "选择教学周",
                                    modifier = Modifier.size(20.dp),
                                )
                                if (state.selectedWeek == state.currentWeek) {
                                    BellPill(
                                        text = "本周",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                            Text(
                                text = dateRangeSubtitle,
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (state.semester != null) {
                        IconButton(
                            onClick = viewModel::previousWeek,
                            enabled = state.selectedWeek > 1,
                        ) {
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
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    IconButton(onClick = { showAdjustments = true }) {
                        BadgedBox(
                            badge = {
                                if (state.adjustments.isNotEmpty()) {
                                    Badge {
                                        Text(
                                            text = "${state.adjustments.size}",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                        )
                                    }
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
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                BellEmptyState(
                    icon = Icons.Default.CalendarMonth,
                    title = stringResource(R.string.timetable_empty),
                    subtitle = "请在首页下拉刷新以同步教务课表",
                )
            }
        } else {
            val todayWeekday = Dates.weekdayOf(LocalDate.now())
            val isCurrentWeek = state.selectedWeek == state.currentWeek

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                // 星期日期表头栏
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier.width(AXIS_WIDTH),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = weekStartDate?.let { "${it.monthValue}月" } ?: "",
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            for (day in 1..7) {
                                val isTodayCol = isCurrentWeek && day == todayWeekday
                                val dayDate = termStartDate?.let { Dates.dateOf(it, state.selectedWeek, day) }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = WEEKDAY_HEADERS[day - 1],
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isTodayCol) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isTodayCol) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                    if (dayDate != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isTodayCol) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        androidx.compose.ui.graphics.Color.Transparent
                                                    },
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "${dayDate.dayOfMonth}",
                                                style = MaterialTheme.typography.labelSmall.tabular(),
                                                fontWeight = if (isTodayCol) FontWeight.Bold else FontWeight.Normal,
                                                color = if (isTodayCol) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        )
                    }
                }

                // 本周考试提示横幅（条件展示）
                if (state.weekExams.isNotEmpty()) {
                    Surface(
                        onClick = onOpenExams,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.EventNote,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "本周有 ${state.weekExams.size} 场考试 · 查看考场与座位",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                // 网格正文 + 底部未排时间课程
                val periods = state.periods
                val maxPeriod = periods.maxOfOrNull { it.periodIndex } ?: 12
                val eventsByWeekday = remember(state.weekEvents) {
                    state.weekEvents.groupBy { it.weekday }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                        ) {
                            Column(modifier = Modifier.width(AXIS_WIDTH)) {
                                for (period in periods) {
                                    PeriodAxisCell(period = period)
                                }
                            }

                            for (day in 1..7) {
                                val isTodayCol = isCurrentWeek && day == todayWeekday
                                val dayEvents = eventsByWeekday[day].orEmpty()
                                DayColumn(
                                    maxPeriod = maxPeriod,
                                    dayEvents = dayEvents,
                                    isToday = isTodayCol,
                                    onSelectEvent = { selectedEvent = it },
                                    dayOfWeek = day,
                                    selectedWeek = state.selectedWeek,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        if (state.unscheduledCourses.isNotEmpty()) {
                            UnscheduledCoursesSection(
                                courses = state.unscheduledCourses,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                            )
                        }
                    }

                    if (state.weekEvents.isEmpty() && state.unscheduledCourses.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            BellEmptyState(
                                icon = Icons.Default.EventBusy,
                                title = "本周暂无排课",
                                subtitle = "可点击顶部周次切换其他教学周",
                            )
                        }
                    }
                }
            }
        }
    }

    if (showWeekPicker) {
        WeekPickerSheet(
            totalWeeks = state.totalWeeks,
            currentWeek = state.currentWeek,
            selectedWeek = state.selectedWeek,
            onSelectWeek = { week ->
                viewModel.selectWeek(week)
                showWeekPicker = false
            },
            onDismiss = { showWeekPicker = false },
        )
    }

    selectedEvent?.let { ev ->
        EventDetailSheet(
            event = ev,
            onDismiss = { selectedEvent = null },
        )
    }

    if (showAdjustments) {
        AdjustmentsSheet(
            adjustments = state.adjustments,
            onDismiss = { showAdjustments = false },
        )
    }
}

@Composable
private fun UnscheduledCoursesSection(
    courses: List<UnscheduledCourse>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BellSectionHeader(
            title = "未排时间课程",
            count = courses.size,
            accentColor = MaterialTheme.colorScheme.secondary,
        )
        BellCard {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                courses.forEachIndexed { index, course ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = course.courseName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            val meta = listOfNotNull(
                                course.courseCode,
                                course.teachers.takeIf { it.isNotEmpty() }?.joinToString("、"),
                                course.hours?.let { "${it.toInt()} 学时" },
                            ).joinToString(" · ")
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
                        course.credits?.let { cr ->
                            BellPill(
                                text = "$cr 学分",
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (index < courses.lastIndex) {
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
            style = MaterialTheme.typography.labelMedium.tabular(),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = period.startTime,
            style = MaterialTheme.typography.labelSmall.tabular().copy(fontSize = 10.sp),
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
    dayOfWeek: Int,
    selectedWeek: Int,
    modifier: Modifier = Modifier,
) {
    val totalHeight = SLOT_HEIGHT * maxPeriod
    val colBg = if (isToday) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.045f)
    } else {
        androidx.compose.ui.graphics.Color.Transparent
    }
    Box(
        modifier = modifier
            .height(totalHeight)
            .padding(horizontal = 1.dp)
            .background(colBg),
    ) {
        // 柔和节次网格横线（午休第4节、晚间第8节底线略深）
        for (p in 1 until maxPeriod) {
            val isMajorBoundary = p == 4 || p == 8
            HorizontalDivider(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = SLOT_HEIGHT * p),
                thickness = if (isMajorBoundary) 0.8.dp else 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(
                    alpha = if (isMajorBoundary) 0.55f else 0.22f,
                ),
            )
        }

        val coveredPeriods = HashSet<Int>()
        for (ev in dayEvents) {
            val start = ev.startPeriod.coerceIn(1, maxPeriod)
            val end = ev.endPeriod.coerceIn(start, maxPeriod)
            val span = (end - start + 1).coerceAtLeast(1)
            val topOffset = SLOT_HEIGHT * (start - 1)
            val blockHeight = SLOT_HEIGHT * span - 3.dp
            val overlapShift = if ((start..end).any { it in coveredPeriods }) 3.dp else 0.dp
            (start..end).forEach { coveredPeriods.add(it) }

            val tone = courseBlockTone(ev.courseCode ?: ev.courseName)

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topOffset + 1.5.dp + overlapShift, start = overlapShift, end = 1.dp)
                    .height(blockHeight.coerceAtLeast(48.dp))
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelectEvent(ev) }
                    .semantics { contentDescription = "${ev.displayName} ${ev.room.orEmpty()}" }
                    // 课程块按「节次 + 星期」错峰落位；切周时同一门课在新周里重新入场
                    .bellEntrance(
                        index = (start - 1) + (dayOfWeek - 1),
                        key = "tt_${ev.id}_w$selectedWeek",
                        offsetY = 12.dp,
                        durationMillis = 460,
                    ),
                shape = RoundedCornerShape(10.dp),
                color = tone.container,
                border = if (ev.isAdjusted) {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary)
                } else {
                    null
                },
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(tone.accent),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(horizontal = 4.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (ev.isAdjusted) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = RoundedCornerShape(4.dp),
                                ) {
                                    Text(
                                        text = "调",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(horizontal = 3.dp, vertical = 0.5.dp),
                                    )
                                }
                            }
                            Text(
                                text = ev.displayName,
                                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 13.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = tone.onContainer,
                                maxLines = if (ev.isAdjusted) 2 else 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val room = ev.room?.takeIf { it.isNotBlank() }
                        if (room != null) {
                            Text(
                                text = room,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp,
                                ),
                                color = tone.onContainer.copy(alpha = 0.82f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Start,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeekPickerSheet(
    totalWeeks: Int,
    currentWeek: Int,
    selectedWeek: Int,
    onSelectWeek: (Int) -> Unit,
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
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "选择教学周",
                style = MaterialTheme.typography.titleLarge,
            )
            val rows = (1..totalWeeks).toList().chunked(5)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (rowWeeks in rows) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (week in rowWeeks) {
                            val isSelected = week == selectedWeek
                            val isCurrent = week == currentWeek
                            val bgColor = when {
                                isSelected -> MaterialTheme.colorScheme.primary
                                isCurrent -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainer
                            }
                            val fgColor = when {
                                isSelected -> MaterialTheme.colorScheme.onPrimary
                                isCurrent -> MaterialTheme.colorScheme.onPrimaryContainer
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                            val border = if (isCurrent && !isSelected) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                null
                            }
                            Surface(
                                onClick = { onSelectWeek(week) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .defaultMinSize(minHeight = 56.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = bgColor,
                                contentColor = fgColor,
                                border = border,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = "$week",
                                        style = MaterialTheme.typography.titleSmall.tabular(),
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (isCurrent) {
                                        Text(
                                            text = "本周",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        )
                                    }
                                }
                            }
                        }
                        repeat(5 - rowWeeks.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EventDetailSheet(
    event: ClassEventEntity,
    onDismiss: () -> Unit,
) {
    val tone = courseBlockTone(event.courseCode ?: event.courseName)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(4.dp))
                        .background(tone.accent),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = event.displayName,
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    if (event.isAdjusted) {
                        BellPill(
                            text = "含调停补课变更",
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }

            BellCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BellMetaRow(
                        icon = Icons.Default.CalendarToday,
                        label = "日期周次",
                        value = "${event.date}（第 ${event.weekNo} 周 周${WEEKDAY_HEADERS.getOrNull(event.weekday - 1) ?: event.weekday}）",
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                    BellMetaRow(
                        icon = Icons.Default.AccessTime,
                        label = "上课时间",
                        value = "第 ${event.startPeriod}-${event.endPeriod} 节（${event.startTime} ~ ${event.endTime}）",
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                    BellMetaRow(
                        icon = Icons.Default.LocationOn,
                        label = "上课地点",
                        value = event.room?.takeIf { it.isNotBlank() } ?: "未排教室",
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                    BellMetaRow(
                        icon = Icons.Default.Person,
                        label = "任课教师",
                        value = event.teacher?.takeIf { it.isNotBlank() } ?: "未标注",
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdjustmentsSheet(
    adjustments: List<com.acgurl.cucbell.data.db.AdjustmentEntity>,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "调停补课记录",
                    style = MaterialTheme.typography.titleLarge,
                )
                BellPill(
                    text = "${adjustments.size}",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            if (adjustments.isEmpty()) {
                BellEmptyState(
                    icon = Icons.Default.SwapHoriz,
                    title = "本学期暂无调停补记录",
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(
                        items = adjustments,
                        key = { it.wid },
                        contentType = { "adjustment" },
                    ) { adj ->
                        val isCancel = adj.typeLabel.contains("停")
                        val pillContainer = if (isCancel) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer
                        }
                        val pillContent = if (isCancel) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        }
                        BellCard(shape = RoundedCornerShape(16.dp)) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    BellPill(
                                        text = adj.typeLabel,
                                        containerColor = pillContainer,
                                        contentColor = pillContent,
                                    )
                                    Text(
                                        text = adj.courseName,
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                )
                                Text(
                                    text = "原安排：${adj.fromSummary}",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "新安排：${adj.toSummary}",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    fontWeight = FontWeight.Medium,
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
