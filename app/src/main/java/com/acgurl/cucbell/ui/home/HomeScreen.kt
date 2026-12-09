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
import androidx.compose.ui.res.stringArrayResource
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
    onOpenReminderCenter: () -> Unit = {},
    onNeedsRenew: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val weekdayNames = stringArrayResource(R.array.weekday_cn_full)
    val today = LocalDate.now()
    val dateLabel = stringResource(
        R.string.home_date_label_full,
        today.monthValue,
        today.dayOfMonth,
        weekdayNames[today.dayOfWeek.value - 1],
    )
    val subtitle = when {
        state.currentWeek > 0 -> stringResource(R.string.ui_home_022, dateLabel, state.currentWeek)
        state.semester != null -> stringResource(R.string.ui_home_023, dateLabel)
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

                state.backgroundStaleHours?.let { staleHours ->
                    item(key = "background_stale_banner", contentType = "banner") {
                        BannerCard(
                            message = stringResource(R.string.home_background_stale_banner, staleHours),
                            actionLabel = stringResource(R.string.home_background_stale_action),
                            isError = false,
                            onAction = onOpenReminderCenter,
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
                                        contentDescription = stringResource(R.string.ui_bell_001),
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
                            title = stringResource(R.string.ui_home_024),
                            count = state.todayEvents.size,
                            accentColor = MaterialTheme.colorScheme.primary,
                            actionLabel = stringResource(R.string.timetable_title),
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
                            title = stringResource(R.string.ui_home_025),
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
internal fun BannerCard(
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
internal fun HeroClassCard(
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
                        text = if (isOngoing) stringResource(R.string.a11y_course_ongoing) else stringResource(R.string.ui_home_026),
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    )
                    BellPill(
                        text = if (focusEvent.startPeriod == focusEvent.endPeriod) {
                            stringResource(R.string.ui_home_027, focusEvent.startPeriod)
                        } else {
                            stringResource(R.string.ui_home_028, focusEvent.startPeriod, focusEvent.endPeriod)
                        },
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (focusEvent.isAdjusted) {
                        BellPill(
                            text = stringResource(R.string.ui_home_029),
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
                            text = focusEvent.room?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.a11y_course_room_unknown),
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
                            stringResource(R.string.ui_home_030)
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                }

                // 考试周没有课时，先把最近一场考试顶上来，别让首页只显示「好好休息」
                val nearestExam = state.upcomingExams.firstOrNull()
                if (nearestExam != null && state.todayEvents.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = listOfNotNull(
                                stringResource(R.string.ui_home_053, nearestExam.courseName),
                                nearestExam.date?.takeLast(5),
                                nearestExam.startTime,
                                nearestExam.room?.takeIf { it.isNotBlank() },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                val tomorrow = state.tomorrowFirstClass
                if (tomorrow != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.ui_home_031, tomorrow.startTime, tomorrow.displayName) +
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
                        text = stringResource(R.string.ui_home_032),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                    )
                }
            }
        }
    }
}

