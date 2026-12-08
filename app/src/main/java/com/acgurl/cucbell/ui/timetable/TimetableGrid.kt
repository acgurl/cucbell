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
import java.time.LocalTime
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

@Composable
internal fun PeriodAxisCell(period: PeriodEntity) {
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
internal fun DayColumn(
    maxPeriod: Int,
    dayEvents: List<ClassEventEntity>,
    isToday: Boolean,
    onSelectEvent: (ClassEventEntity) -> Unit,
    dayOfWeek: Int,
    selectedWeek: Int,
    periods: List<PeriodEntity> = emptyList(),
    now: LocalTime? = null,
    modifier: Modifier = Modifier,
) {
    val totalHeight = SLOT_HEIGHT * maxPeriod
    val colBg = if (isToday) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.045f)
    } else {
        androidx.compose.ui.graphics.Color.Transparent
    }
    val nowLineY = if (isToday && now != null) {
        val nowMinutes = now.hour * 60 + now.minute
        periods.firstOrNull { period ->
            period.periodIndex in 1..maxPeriod &&
                minutesOf(period.startTime)?.let { nowMinutes >= it } == true &&
                minutesOf(period.endTime)?.let { nowMinutes < it } == true
        }?.let { period ->
            val start = minutesOf(period.startTime) ?: return@let null
            val end = minutesOf(period.endTime) ?: return@let null
            val fraction = ((nowMinutes - start).toFloat() / (end - start).coerceAtLeast(1))
                .coerceIn(0f, 1f)
            SLOT_HEIGHT * (period.periodIndex - 1) + SLOT_HEIGHT * fraction
        }
    } else {
        null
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
                                        text = stringResource(R.string.ui_home_033),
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

        // 今日当前时间线：只在今天这一列覆盖一条细线，帮助快速定位「现在上到哪一节」。
        nowLineY?.let { y ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = y)
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.85f)),
            )
            Box(
                modifier = Modifier
                    .offset(x = (-3).dp, y = y - 3.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error),
            )
        }
    }
}

internal fun minutesOf(time: String): Int? =
    runCatching { LocalTime.parse(time) }.getOrNull()?.let { it.hour * 60 + it.minute }

