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
internal fun BentoQuickOverview(
    state: HomeViewModel.HomeUiState,
    onOpenLedger: () -> Unit,
    onOpenTodos: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val nextAlarm = state.nextAlarm
    val hasPendingAlarm = state.pendingAlarmCount > 0
    val alarmContainer = if (hasPendingAlarm) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val alarmContent = if (hasPendingAlarm) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val alarmAccent = if (hasPendingAlarm) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.primary
    }
    val alarmValue = if (nextAlarm != null) {
        "%02d:%02d".format(nextAlarm.hour, nextAlarm.minute)
    } else {
        stringResource(R.string.ui_home_001)
    }
    val alarmSubtitle = when {
        hasPendingAlarm -> stringResource(R.string.ui_home_002, state.pendingAlarmCount)
        nextAlarm != null -> stringResource(R.string.ui_home_003, nextAlarm.label.removePrefix("[CUC]"), state.writtenAlarmCount)
        else -> stringResource(R.string.ui_home_004)
    }

    val hasOverdue = state.overdueTodoCount > 0
    val todoContainer = if (hasOverdue) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val todoContent = if (hasOverdue) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val todoAccent = if (hasOverdue) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val nearestTodo = state.upcomingTodos.firstOrNull()
    val todoSubtitle = when {
        hasOverdue -> stringResource(R.string.ui_home_005, state.overdueTodoCount)
        nearestTodo != null -> Dates.formatRelativeRemaining(nearestTodo.endAtEpoch)
        else -> stringResource(R.string.ui_home_006)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BellKpiTile(
            title = stringResource(R.string.ui_home_007),
            value = alarmValue,
            subtitle = alarmSubtitle,
            icon = Icons.Default.Alarm,
            containerColor = alarmContainer,
            contentColor = alarmContent,
            accentColor = alarmAccent,
            onClick = onOpenLedger,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        BellKpiTile(
            title = stringResource(R.string.todos_title),
            value = "${state.activeTodoCount}",
            subtitle = todoSubtitle,
            icon = Icons.Default.Checklist,
            containerColor = todoContainer,
            contentColor = todoContent,
            accentColor = todoAccent,
            onClick = onOpenTodos,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
    }
}

@Composable
internal fun UpcomingExamHeroCard(
    exams: List<ExamItem>,
    onOpenExams: () -> Unit,
    onShowLive: (ExamItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val first = exams.first()
    val nowEpoch = System.currentTimeMillis()
    val countdown = first.startAtEpoch?.let { Dates.formatRelativeRemaining(it, nowEpoch) } ?: stringResource(R.string.ui_home_008)
    val timeText = listOfNotNull(first.date?.substring(5), first.startTime).joinToString(" ")
    val locationText = listOfNotNull(
        first.room?.takeIf { it.isNotBlank() },
        first.seatNumber?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.ui_exams_017, it) },
    ).joinToString(" · ").ifBlank { stringResource(R.string.ui_exams_016) }

    BellHeroSurface(
        modifier = modifier,
        onClick = onOpenExams,
        shape = RoundedCornerShape(20.dp),
        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        glowColor = MaterialTheme.colorScheme.tertiary,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BellPill(
                        text = stringResource(R.string.ui_home_009),
                        containerColor = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.EventNote,
                                contentDescription = null,
                                modifier = Modifier.size(11.dp),
                            )
                        },
                    )
                    BellPill(
                        text = countdown,
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    if (exams.size > 1) {
                        Text(
                            text = stringResource(R.string.ui_home_010, exams.size),
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
                        )
                    }
                }
                Text(
                    text = first.courseName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOfNotNull(timeText.takeIf { it.isNotBlank() }, locationText).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.86f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (first.startAtEpoch != null && first.startAtEpoch > nowEpoch) {
                Surface(
                    onClick = { onShowLive(first) },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = stringResource(R.string.ui_home_011),
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.ui_home_012),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CampusQuickStrip(
    snapshot: CampusRepository.CampusSnapshot,
    hasSavedInetCredentials: Boolean,
    academicSnapshot: AcademicRepository.AcademicSnapshot,
    onOpenCard: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenClassrooms: () -> Unit,
    onOpenAcademic: () -> Unit,
    onOpenInet: () -> Unit,
    onOpenNotices: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardValue = snapshot.cardAccount?.let { "¥${CardNormalizer.formatYuan(it.balance)}" } ?: stringResource(R.string.ui_home_013)
    val libValue = snapshot.libraryOverview?.seats?.let { stringResource(R.string.ui_campus_017, it.remaining) }
        ?: snapshot.libraryOverview?.occupancy?.let {
            if (snapshot.libraryOverview.occupancyEstimatedFromSeats) stringResource(R.string.ui_campus_016, it.current) else "${it.current}/${it.total}"
        }
        ?: stringResource(R.string.ui_home_013)
    val classroomValue = if (snapshot.classroomBuildings.isNotEmpty()) {
        stringResource(R.string.ui_home_014, snapshot.classroomBuildings.size)
    } else {
        stringResource(R.string.ui_home_015)
    }
    val gpa = academicSnapshot.grades.takeIf { it.isNotEmpty() }?.let {
        AcademicNormalizer.computeGpaSummary(it).gpa
    }
    val academicValue = gpa?.let { "GPA %.2f".format(Locale.US, it) } ?: stringResource(R.string.ui_home_016)
    val inetValue = when {
        (snapshot.inetLoggedIn || hasSavedInetCredentials) && snapshot.inetHome != null ->
            snapshot.inetHome.account.availableTraffic ?: stringResource(R.string.ui_home_017)
        hasSavedInetCredentials -> stringResource(R.string.ui_campus_009)
        else -> stringResource(R.string.ui_campus_010)
    }
    val unreadCount = snapshot.latestNotices.count { !it.read }
    val noticeValue = when {
        unreadCount > 0 -> stringResource(R.string.ui_home_018, unreadCount)
        snapshot.latestNotices.isNotEmpty() -> stringResource(R.string.ui_home_019, snapshot.latestNotices.size)
        else -> stringResource(R.string.ui_home_013)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CampusStripTile(
                icon = Icons.Default.CreditCard,
                label = stringResource(R.string.campus_card_title),
                value = cardValue,
                onClick = onOpenCard,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CampusStripTile(
                icon = Icons.Default.LocalLibrary,
                label = stringResource(R.string.ui_campus_025),
                value = libValue,
                onClick = onOpenLibrary,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CampusStripTile(
                icon = Icons.Default.MeetingRoom,
                label = stringResource(R.string.ui_home_020),
                value = classroomValue,
                onClick = onOpenClassrooms,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CampusStripTile(
                icon = Icons.Default.School,
                label = stringResource(R.string.ui_home_021),
                value = academicValue,
                onClick = onOpenAcademic,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CampusStripTile(
                icon = Icons.Default.Wifi,
                label = stringResource(R.string.ui_campus_040),
                value = inetValue,
                onClick = onOpenInet,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CampusStripTile(
                icon = Icons.Default.Campaign,
                label = stringResource(R.string.campus_notices_title),
                value = noticeValue,
                onClick = onOpenNotices,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}

@Composable
internal fun CampusStripTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 22.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

