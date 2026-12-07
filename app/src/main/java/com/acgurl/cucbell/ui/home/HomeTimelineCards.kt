package com.acgurl.cucbell.ui.home

import com.acgurl.cucbell.sync.*

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.parsing.AcademicNormalizer
import com.acgurl.cucbell.parsing.CardNormalizer
import com.acgurl.cucbell.parsing.ExamItem
import com.acgurl.cucbell.sync.AcademicRepository
import com.acgurl.cucbell.sync.CampusRepository
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellHeroSurface
import com.acgurl.cucbell.ui.components.BellKpiTile
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.ui.theme.BellMotion
import com.acgurl.cucbell.ui.todos.TodoDetailSheet
import com.acgurl.cucbell.util.Dates
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

@Composable
internal fun TodayTimelineCard(
    events: List<ClassEventEntity>,
    currentClassId: Long?,
    nextClassId: Long?,
) {
    BellCard {
        if (events.isEmpty()) {
            Text(
                text = stringResource(R.string.home_today_free),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
            )
        } else {
            val nowTime = LocalTime.now()
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                events.forEachIndexed { index, ev ->
                    val endTime = Dates.parseLocalTime(ev.endTime)
                    val isFinished = endTime != null && !endTime.isAfter(nowTime) && ev.id != currentClassId
                    val isHighlighted = ev.id == currentClassId || ev.id == nextClassId

                    TimelineCourseRow(
                        event = ev,
                        isHighlighted = isHighlighted,
                        isOngoing = ev.id == currentClassId,
                        isFinished = isFinished,
                        showTopLine = index > 0,
                        showBottomLine = index < events.lastIndex,
                    )
                    if (index < events.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 82.dp, end = 16.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun TimelineCourseRow(
    event: ClassEventEntity,
    isHighlighted: Boolean,
    isOngoing: Boolean,
    isFinished: Boolean,
    showTopLine: Boolean,
    showBottomLine: Boolean,
) {
    val contentAlpha = if (isFinished) 0.52f else 1f
    val dotColor = when {
        isOngoing -> MaterialTheme.colorScheme.primary
        isHighlighted -> MaterialTheme.colorScheme.tertiary
        isFinished -> MaterialTheme.colorScheme.outlineVariant
        else -> MaterialTheme.colorScheme.secondary
    }
    val lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val statusLabel = stringResource(
        when {
            isOngoing -> R.string.a11y_course_ongoing
            isFinished -> R.string.a11y_course_finished
            else -> R.string.a11y_course_upcoming
        },
    )
    val roomLabel = event.room?.takeIf { it.isNotBlank() } ?: stringResource(R.string.a11y_course_room_unknown)
    val courseDescription = stringResource(
        R.string.a11y_timeline_course,
        event.startTime,
        event.endTime,
        event.displayName,
        roomLabel,
        statusLabel,
    )
    // 只有正在上课的行才需要脉冲；否则当天每一行都会常驻一个 60fps 无限动画
    val pulseProgress = if (isOngoing) {
        val pulse = rememberInfiniteTransition(label = "timelinePulse")
        val progress by pulse.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = BellMotion.Emphasized)),
            label = "pulse",
        )
        progress
    } else {
        0f
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(horizontal = 16.dp)
            .alpha(contentAlpha)
            .semantics(mergeDescendants = true) { contentDescription = courseDescription },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .width(50.dp)
                .padding(vertical = 10.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                text = event.startTime,
                style = MaterialTheme.typography.bodyMedium.tabular(),
                fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.SemiBold,
                color = if (isHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = event.endTime,
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(
            modifier = Modifier
                .width(24.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .width(1.5.dp)
                    .weight(1f)
                    .background(if (showTopLine) lineColor else androidx.compose.ui.graphics.Color.Transparent),
            )
            Box(
                modifier = Modifier.size(22.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isOngoing) {
                    Box(
                        modifier = Modifier
                            .size((8 + 14 * pulseProgress).dp)
                            .clip(CircleShape)
                            .background(dotColor.copy(alpha = 0.28f * (1f - pulseProgress))),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(if (isHighlighted) 10.dp else 8.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Box(
                modifier = Modifier
                    .width(1.5.dp)
                    .weight(1f)
                    .background(if (showBottomLine) lineColor else androidx.compose.ui.graphics.Color.Transparent),
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = event.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isHighlighted) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (event.isAdjusted) {
                    BellPill(
                        text = stringResource(R.string.ui_home_033),
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
            val room = event.room?.takeIf { it.isNotBlank() } ?: stringResource(R.string.a11y_course_room_unknown)
            val teacher = event.teacher?.takeIf { it.isNotBlank() }
            Text(
                text = if (teacher != null) "$room · $teacher" else room,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun TodoSummaryListCard(
    todos: List<TodoEntity>,
    onSelectTodo: (TodoEntity) -> Unit,
) {
    BellCard {
        if (todos.isEmpty()) {
            Text(
                text = stringResource(R.string.home_todos_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
            )
        } else {
            val nowEpoch = System.currentTimeMillis()
            Column {
                todos.forEachIndexed { index, todo ->
                    val remainingMillis = todo.endAtEpoch?.minus(nowEpoch)
                    val isUrgent = remainingMillis != null && remainingMillis <= 24 * 3_600_000L
                    val dotColor = when {
                        isUrgent -> MaterialTheme.colorScheme.error
                        todo.isImportant -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clickable { onSelectTodo(todo) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = todo.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (todo.isImportant) {
                                    Icon(
                                        imageVector = Icons.Filled.Star,
                                        contentDescription = stringResource(R.string.todos_filter_important),
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            todo.courseName?.takeIf { it.isNotBlank() }?.let { course ->
                                Text(
                                    text = course,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        BellPill(
                            text = Dates.formatRelativeRemaining(todo.endAtEpoch, nowEpoch),
                            containerColor = if (isUrgent) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (isUrgent) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    if (index < todos.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 34.dp, end = 16.dp),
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
internal fun SyncAndProfileFooterCard(state: HomeViewModel.HomeUiState) {
    BellCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val initial = state.profile?.name?.firstOrNull()?.toString() ?: "C"
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = initial,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = state.profile?.let { "${it.name} · ${it.xh}" } ?: stringResource(R.string.ui_home_034),
                        style = MaterialTheme.typography.titleSmall.tabular(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val info = state.profile?.let {
                        listOfNotNull(it.college, it.major, it.className).joinToString(" · ")
                    }
                    if (!info.isNullOrBlank()) {
                        Text(
                            text = info,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SyncStampColumn(
                    label = stringResource(R.string.ui_home_035),
                    epoch = state.bkjwLastSync,
                    modifier = Modifier.weight(1f),
                )
                SyncStampColumn(
                    label = stringResource(R.string.ui_home_036),
                    epoch = state.lmsLastSync,
                    modifier = Modifier.weight(1f),
                )
            }

            if (!state.lastSyncError.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.ui_campus_043, state.lastSyncError),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun SyncStampColumn(
    label: String,
    epoch: Long?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = epoch?.let { Dates.formatLocalDateTime(it) } ?: stringResource(R.string.ui_campus_044),
            style = MaterialTheme.typography.bodySmall.tabular(),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
