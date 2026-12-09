package com.acgurl.cucbell.ui.timetable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringArrayResource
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
import android.widget.Toast
import com.acgurl.cucbell.AppGraph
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

internal val SLOT_HEIGHT: Dp = 56.dp
internal val AXIS_WIDTH: Dp = 38.dp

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
    var exportingIcs by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 当前时间线每分钟刷新一次；只在当前周渲染。
    val now by produceState(initialValue = LocalTime.now()) {
        while (true) {
            value = LocalTime.now()
            delay(60_000L)
        }
    }
    val density = LocalDensity.current
    val scrollState = rememberScrollState()

    // 回到当前周时自动滚到当前节次附近（上方留一行），避免每次手动下滑。
    LaunchedEffect(state.selectedWeek, state.periods) {
        if (state.selectedWeek != state.currentWeek) return@LaunchedEffect
        val nowMinutes = now.hour * 60 + now.minute
        val currentPeriod = state.periods.firstOrNull { period ->
            period.periodIndex in 1..12 &&
                minutesOf(period.startTime)?.let { nowMinutes >= it } == true &&
                minutesOf(period.endTime)?.let { nowMinutes < it } == true
        } ?: return@LaunchedEffect
        val target = SLOT_HEIGHT * (currentPeriod.periodIndex - 2).coerceAtLeast(0)
        scrollState.animateScrollTo(with(density) { target.toPx().toInt() })
    }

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
                                    text = stringResource(R.string.ui_courses_028, state.selectedWeek),
                                    style = MaterialTheme.typography.titleLarge.tabular(),
                                )
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = stringResource(R.string.ui_timetable_001),
                                    modifier = Modifier.size(20.dp),
                                )
                                if (state.selectedWeek == state.currentWeek) {
                                    BellPill(
                                        text = stringResource(R.string.ui_timetable_002),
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
                    IconButton(
                        enabled = !exportingIcs,
                        onClick = {
                            state.semester?.let { semester ->
                                exportingIcs = true
                                scope.launch {
                                    try {
                                        val events = AppGraph.database.classEventDao()
                                            .getAllForTerm(semester.xnxqdm)
                                        if (events.isEmpty()) {
                                            Toast.makeText(
                                                context,
                                                R.string.timetable_share_empty,
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                            return@launch
                                        }
                                        // 考试只带当前学期已缓存的那一场次，切换到别的学期看过也不混进来
                                        AppGraph.academicRepository.ensureLoaded()
                                        val exams = AppGraph.academicRepository.snapshot.value.examSnapshot
                                            ?.takeIf { it.termCode == semester.xnxqdm }
                                            ?.exams
                                            .orEmpty()
                                        val file = writeTimetableIcs(context, semester, events, exams)
                                        shareTimetableIcs(context, file)
                                    } catch (error: Throwable) {
                                        if (error is kotlinx.coroutines.CancellationException) throw error
                                        Toast.makeText(
                                            context,
                                            R.string.timetable_share_failed,
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    } finally {
                                        exportingIcs = false
                                    }
                                }
                            }
                        },
                    ) {
                        if (exportingIcs) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = stringResource(R.string.timetable_share),
                            )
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
                    subtitle = stringResource(R.string.ui_timetable_003),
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
                                    text = weekStartDate?.let { stringResource(R.string.ui_timetable_004, it.monthValue) } ?: "",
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
                                        text = stringArrayResource(R.array.weekday_short)[day - 1],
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
                                text = stringResource(R.string.ui_timetable_005, state.weekExams.size),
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

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        // 左右滑动切周：与纵向滚动共用同一个手势区，横向超过 64dp 才翻页
                        .pointerInput(state.selectedWeek, state.totalWeeks) {
                            var dragTotal = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { dragTotal = 0f },
                                onDragEnd = {
                                    val threshold = 64.dp.toPx()
                                    when {
                                        dragTotal <= -threshold -> viewModel.nextWeek()
                                        dragTotal >= threshold -> viewModel.previousWeek()
                                    }
                                    dragTotal = 0f
                                },
                                onDragCancel = { dragTotal = 0f },
                            ) { change, dragAmount ->
                                dragTotal += dragAmount
                                change.consume()
                            }
                        },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState),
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
                                    periods = periods,
                                    now = if (isCurrentWeek) now else null,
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
                                title = stringResource(R.string.ui_timetable_006),
                                subtitle = stringResource(R.string.ui_timetable_007),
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
internal fun UnscheduledCoursesSection(
    courses: List<UnscheduledCourse>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BellSectionHeader(
            title = stringResource(R.string.ui_timetable_008),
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
                                course.hours?.let { stringResource(R.string.ui_timetable_009, it.toInt()) },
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
                                text = stringResource(R.string.ui_academic_024, cr),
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

