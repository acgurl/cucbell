package com.acgurl.cucbell.ui.home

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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.AlarmLedgerEntity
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

private val WEEKDAY_CN = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/**
 * 首页（视觉层级重构版）：
 * Tier 1 Hero 焦点课卡 → Tier 2 双列 Bento（闹钟/待办） → Tier 3 今日时间轴 & 待办清单 → Tier 4 账号与同步状态。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenLedger: () -> Unit,
    onOpenTodos: () -> Unit,
    onOpenTimetable: () -> Unit,
    onOpenCampusQr: () -> Unit = {},
    onOpenCard: () -> Unit = {},
    onOpenInet: () -> Unit = {},
    onOpenNotices: () -> Unit = {},
    onOpenExams: () -> Unit = {},
    onOpenAcademic: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
    onOpenClassrooms: () -> Unit = {},
    onNeedsRenew: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    val today = LocalDate.now()
    val dateLabel = "${today.monthValue}月${today.dayOfMonth}日 ${WEEKDAY_CN[today.dayOfWeek.value - 1]}"
    val subtitle = when {
        state.currentWeek > 0 -> "$dateLabel · 第 ${state.currentWeek} 周"
        state.semester != null -> "$dateLabel · 非教学周"
        else -> dateLabel
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    Surface(
                        onClick = onOpenCampusQr,
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .defaultMinSize(minHeight = 36.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.QrCode2,
                                contentDescription = stringResource(R.string.campus_qr_open),
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.campus_qr_title),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    BellRefreshAction(
                        refreshing = state.syncing,
                        contentDescription = stringResource(R.string.home_refresh),
                        onClick = { viewModel.refresh(context) },
                    )                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.syncing,
            onRefresh = { viewModel.refresh(context) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (state.needsRenew) {
                    item(key = "renew_banner", contentType = "banner") {
                        BannerCard(
                            message = stringResource(R.string.home_renew_banner),
                            actionLabel = stringResource(R.string.home_renew_action),
                            isError = true,
                            onAction = onNeedsRenew,
                        )
                    }
                }

                if (state.pendingAlarmCount > 0) {
                    item(key = "pending_alarms_banner", contentType = "banner") {
                        BannerCard(
                            message = stringResource(R.string.home_pending_alarm_banner, state.pendingAlarmCount),
                            actionLabel = stringResource(R.string.home_pending_alarm_action),
                            isError = false,
                            onAction = { viewModel.flushPendingAlarms(context) },
                        )
                    }
                }

                if (!state.statusMessage.isNullOrBlank()) {
                    item(key = "status_msg", contentType = "status_msg") {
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

                // Tier 1: Hero 焦点卡片
                item(key = "hero_class_card", contentType = "hero") {
                    HeroClassCard(
                        state = state,
                        onOpenTimetable = onOpenTimetable,
                        modifier = Modifier.bellEntrance(index = 0, key = "home_hero"),
                    )
                }

                // Tier 1.5: 条件式近期考试卡片（仅未来 14 天有考试时展示）
                if (state.upcomingExams.isNotEmpty()) {
                    item(key = "upcoming_exam_card", contentType = "exam_hero") {
                        UpcomingExamHeroCard(
                            exams = state.upcomingExams,
                            onOpenExams = onOpenExams,
                            onShowLive = { exam -> viewModel.showExamInLiveIsland(exam, context) },
                            modifier = Modifier.bellEntrance(index = 1, key = "home_exam_hero"),
                        )
                    }
                }

                // Tier 2: 双列 Bento 速览
                item(key = "bento_row", contentType = "bento") {
                    BentoQuickOverview(
                        state = state,
                        onOpenLedger = onOpenLedger,
                        onOpenTodos = onOpenTodos,
                        modifier = Modifier.bellEntrance(index = 2, key = "home_bento"),
                    )
                }

                // Tier 2.5: 校园速览 2×3 快捷网格
                item(key = "campus_quick_strip", contentType = "campus_strip") {
                    CampusQuickStrip(
                        snapshot = state.campusSnapshot,
                        hasSavedInetCredentials = state.hasSavedInetCredentials,
                        academicSnapshot = state.academicSnapshot,
                        onOpenCard = onOpenCard,
                        onOpenLibrary = onOpenLibrary,
                        onOpenClassrooms = onOpenClassrooms,
                        onOpenAcademic = onOpenAcademic,
                        onOpenInet = onOpenInet,
                        onOpenNotices = onOpenNotices,
                        modifier = Modifier.bellEntrance(index = 3, key = "home_campus_strip"),
                    )
                }

                // Tier 3: 今日课表时间轴
                item(key = "today_timeline", contentType = "timeline") {
                    Column(
                        modifier = Modifier.bellEntrance(index = 4, key = "home_timeline"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BellSectionHeader(
                            title = "今日课表",
                            count = state.todayEvents.size,
                            accentColor = MaterialTheme.colorScheme.primary,
                            actionLabel = "周课表",
                            onAction = onOpenTimetable,
                        )
                        TodayTimelineCard(
                            events = state.todayEvents,
                            currentClassId = state.currentClass?.id,
                            nextClassId = state.nextClass?.id,
                        )
                    }
                }

                // Tier 3: 近期待办清单
                item(key = "upcoming_todos", contentType = "todos") {
                    Column(
                        modifier = Modifier.bellEntrance(index = 5, key = "home_todos"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BellSectionHeader(
                            title = "近期待办",
                            count = state.activeTodoCount,
                            accentColor = if (state.overdueTodoCount > 0) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.tertiary
                            },
                            actionLabel = stringResource(R.string.home_todos_all),
                            onAction = onOpenTodos,
                        )
                        TodoSummaryListCard(
                            todos = state.upcomingTodos,
                            onSelectTodo = viewModel::openTodoDetail,
                        )
                    }
                }

                // Tier 4: 账号与同步底栏
                item(key = "sync_profile_card", contentType = "profile") {
                    Column(
                        modifier = Modifier.bellEntrance(index = 6, key = "home_profile"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BellSectionHeader(title = stringResource(R.string.home_sync_status_title))
                        SyncAndProfileFooterCard(state = state)
                    }
                }
            }
        }
    }

    state.selectedTodo?.let { selected ->
        TodoDetailSheet(
            todo = selected,
            loadState = state.detailLoadState,
            openingUploadId = state.openingUploadId,
            onDismiss = viewModel::closeTodoDetail,
            onRefreshDetail = viewModel::refreshSelectedDetail,
            onToggleImportant = { viewModel.toggleTodoImportant(selected, context) },
            onShowLiveIsland = { viewModel.showTodoInLiveIsland(selected, context) },
            onOpenInBrowser = { viewModel.openTodoInBrowser(selected, context) },
            onOpenUpload = { upload -> viewModel.openUpload(upload, context) },
            onNeedsRenew = onNeedsRenew,
        )
    }
}

@Composable
private fun BannerCard(
    message: String,
    actionLabel: String,
    isError: Boolean,
    onAction: () -> Unit,
) {
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (isError) Icons.Default.Warning else Icons.Default.Alarm,
                contentDescription = null,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onAction,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(text = actionLabel, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun HeroClassCard(
    state: HomeViewModel.HomeUiState,
    onOpenTimetable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusEvent = state.currentClass ?: state.nextClass
    val isOngoing = state.currentClass != null

    BellHeroSurface(
        modifier = modifier,
        onClick = onOpenTimetable,
        // 焦点卡始终用主色容器：它是首页的视觉锚点，「正在上课 / 下一节 / 已结束」由胶囊文案区分
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        glowColor = MaterialTheme.colorScheme.primary,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (focusEvent != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BellPill(
                        text = if (isOngoing) "正在上课" else "下一节课",
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    )
                    BellPill(
                        text = if (focusEvent.startPeriod == focusEvent.endPeriod) {
                            "第 ${focusEvent.startPeriod} 节"
                        } else {
                            "第 ${focusEvent.startPeriod}-${focusEvent.endPeriod} 节"
                        },
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (focusEvent.isAdjusted) {
                        BellPill(
                            text = "调课",
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "${focusEvent.startTime} – ${focusEvent.endTime}",
                        style = MaterialTheme.typography.titleSmall.tabular(),
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    )
                }

                Text(
                    text = focusEvent.displayName,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                        )
                        Text(
                            text = focusEvent.room?.takeIf { it.isNotBlank() } ?: "地点待定",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f),
                        )
                    }
                    focusEvent.teacher?.takeIf { it.isNotBlank() }?.let { teacher ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                            )
                            Text(
                                text = teacher,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.EventAvailable,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = if (state.todayEvents.isEmpty()) {
                            stringResource(R.string.home_today_free)
                        } else {
                            "今日课程已全部结束"
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                }

                val tomorrow = state.tomorrowFirstClass
                if (tomorrow != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "明早首节 ${tomorrow.startTime} · ${tomorrow.displayName}" +
                                (tomorrow.room?.takeIf { it.isNotBlank() }?.let { " @ $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                } else {
                    Text(
                        text = "点击查看完整周课表安排",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                    )
                }
            }
        }
    }
}

@Composable
private fun BentoQuickOverview(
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
private fun UpcomingExamHeroCard(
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
private fun CampusQuickStrip(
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
private fun CampusStripTile(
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

@Composable
private fun TodayTimelineCard(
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
private fun TimelineCourseRow(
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
    // 正在上课：时间轴圆点向外扩散一圈光环
    val pulse = rememberInfiniteTransition(label = "timelinePulse")
    val pulseProgress by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = BellMotion.Emphasized)),
        label = "pulse",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(horizontal = 16.dp)
            .alpha(contentAlpha),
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
                        text = "调",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
            val room = event.room?.takeIf { it.isNotBlank() } ?: "地点待定"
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
private fun TodoSummaryListCard(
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
                                        contentDescription = "重要",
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
private fun SyncAndProfileFooterCard(state: HomeViewModel.HomeUiState) {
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
                        text = state.profile?.let { "${it.name} · ${it.xh}" } ?: "未获取学籍信息",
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
                    label = "教务最近同步",
                    epoch = state.bkjwLastSync,
                    modifier = Modifier.weight(1f),
                )
                SyncStampColumn(
                    label = "畅课最近同步",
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
                        text = "最近异常：${state.lastSyncError}",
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
private fun SyncStampColumn(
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
            text = epoch?.let { Dates.formatLocalDateTime(it) } ?: "未同步",
            style = MaterialTheme.typography.bodySmall.tabular(),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
