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
        "暂无"
    }
    val alarmSubtitle = when {
        hasPendingAlarm -> "${state.pendingAlarmCount} 条待写入时钟"
        nextAlarm != null -> "${nextAlarm.label.removePrefix("[CUC]")} · 已建 ${state.writtenAlarmCount} 条"
        else -> "窗口内暂无早八"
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
        hasOverdue -> "${state.overdueTodoCount} 条已过期"
        nearestTodo != null -> Dates.formatRelativeRemaining(nearestTodo.endAtEpoch)
        else -> "当前已全部清空"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BellKpiTile(
            title = "早八闹钟",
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
            title = "畅课待办",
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
    val countdown = first.startAtEpoch?.let { Dates.formatRelativeRemaining(it, nowEpoch) } ?: "即将开考"
    val timeText = listOfNotNull(first.date?.substring(5), first.startTime).joinToString(" ")
    val locationText = listOfNotNull(
        first.room?.takeIf { it.isNotBlank() },
        first.seatNumber?.takeIf { it.isNotBlank() }?.let { "座位 $it" },
    ).joinToString(" · ").ifBlank { "考场待定" }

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
                        text = "近期考试",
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
                            text = "共 ${exams.size} 场",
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
                            contentDescription = "弹出考试实况小窗",
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "实况",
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
    val cardValue = snapshot.cardAccount?.let { "¥${CardNormalizer.formatYuan(it.balance)}" } ?: "点击查看"
    val libValue = snapshot.libraryOverview?.seats?.let { "余${it.remaining}座" }
        ?: snapshot.libraryOverview?.occupancy?.let {
            if (snapshot.libraryOverview.occupancyEstimatedFromSeats) "约${it.current}人" else "${it.current}/${it.total}"
        }
        ?: "点击查看"
    val classroomValue = if (snapshot.classroomBuildings.isNotEmpty()) {
        "${snapshot.classroomBuildings.size} 栋楼"
    } else {
        "查空教室"
    }
    val gpa = academicSnapshot.grades.takeIf { it.isNotEmpty() }?.let {
        AcademicNormalizer.computeGpaSummary(it).gpa
    }
    val academicValue = gpa?.let { "GPA %.2f".format(Locale.US, it) } ?: "查成绩"
    val inetValue = when {
        (snapshot.inetLoggedIn || hasSavedInetCredentials) && snapshot.inetHome != null ->
            snapshot.inetHome.account.availableTraffic ?: "已登录"
        hasSavedInetCredentials -> "待续期"
        else -> "未登录"
    }
    val unreadCount = snapshot.latestNotices.count { !it.read }
    val noticeValue = when {
        unreadCount > 0 -> "$unreadCount 未读"
        snapshot.latestNotices.isNotEmpty() -> "${snapshot.latestNotices.size} 条"
        else -> "点击查看"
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
                label = "校园卡",
                value = cardValue,
                onClick = onOpenCard,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CampusStripTile(
                icon = Icons.Default.LocalLibrary,
                label = "图书馆",
                value = libValue,
                onClick = onOpenLibrary,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CampusStripTile(
                icon = Icons.Default.MeetingRoom,
                label = "空教室",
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
                label = "成绩单",
                value = academicValue,
                onClick = onOpenAcademic,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CampusStripTile(
                icon = Icons.Default.Wifi,
                label = "校园网",
                value = inetValue,
                onClick = onOpenInet,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CampusStripTile(
                icon = Icons.Default.Campaign,
                label = "校园公告",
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

