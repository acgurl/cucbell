package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AlarmAdd
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.components.BellRenewBanner
import com.acgurl.cucbell.ui.components.BellDetailTopBar
import com.acgurl.cucbell.ui.components.BellStatusBanner
import com.acgurl.cucbell.parsing.ExamItem
import com.acgurl.cucbell.parsing.UnscheduledExamItem
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellKpiTile
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.util.Dates
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 考试安排详情页：
 * 学期切换 + 汇总 KPI + 已排考卡片（高亮考场座位 + 一键实况小窗/考前闹钟） + 未排考科目。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExamsScreen(
    onBack: () -> Unit,
    onNeedsRenew: () -> Unit,
    viewModel: ExamsViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snap = state.examSnapshot
    val nowEpoch = System.currentTimeMillis()

    Scaffold(
        topBar = {
            BellDetailTopBar(
                title = stringResource(R.string.campus_exams_title),
                subtitle = snap?.examBatchName?.takeIf { it.isNotBlank() }
                    ?: state.selectedTermCode
                    ?: stringResource(R.string.ui_exams_001),
                onBack = onBack,
                actions = {
                    BellRefreshAction(
                        refreshing = state.refreshing,
                        contentDescription = stringResource(R.string.ui_exams_002),
                        onClick = { viewModel.refresh() },
                    )
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { viewModel.refresh() },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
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

                if (state.terms.size > 1) {
                    item(key = "term_chips") {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(state.terms.take(8), key = { it.code ?: it.name.orEmpty() }) { term ->
                                val code = term.code ?: return@items
                                FilterChip(
                                    selected = code == state.selectedTermCode,
                                    onClick = { viewModel.selectTerm(code) },
                                    label = { Text(text = term.name ?: code, style = MaterialTheme.typography.labelMedium.tabular()) },
                                )
                            }
                        }
                    }
                }

                if (snap != null) {
                    val upcomingExams = snap.exams.filter { it.endAtEpoch == null || it.endAtEpoch > nowEpoch }
                    val nearest = upcomingExams.firstOrNull { it.startAtEpoch != null && it.startAtEpoch > nowEpoch }

                    item(key = "kpi_row") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            BellKpiTile(
                                title = stringResource(R.string.ui_exams_003),
                                value = "${snap.scheduledCount}",
                                subtitle = nearest?.let {
                                    stringResource(R.string.ui_exams_004, it.courseName)
                                } ?: stringResource(R.string.ui_exams_005),
                                icon = Icons.AutoMirrored.Filled.EventNote,
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            BellKpiTile(
                                title = stringResource(R.string.ui_exams_006),
                                value = "${snap.unscheduledCount}",
                                subtitle = nearest?.startAtEpoch?.let { Dates.formatRelativeRemaining(it, nowEpoch) }
                                    ?: stringResource(R.string.ui_exams_007),
                                icon = Icons.Default.AccessTime,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                accentColor = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                    }

                    if (snap.exams.isEmpty() && snap.unscheduledExams.isEmpty()) {
                        item(key = "empty_exams") {
                            BellCard {
                                BellEmptyState(
                                    icon = Icons.AutoMirrored.Filled.EventNote,
                                    title = stringResource(R.string.ui_exams_008),
                                    subtitle = stringResource(R.string.ui_exams_009),
                                )
                            }
                        }
                    } else {
                        if (snap.exams.isNotEmpty()) {
                            item(key = "scheduled_header") {
                                BellSectionHeader(
                                    title = stringResource(R.string.ui_exams_010),
                                    count = snap.exams.size,
                                    accentColor = MaterialTheme.colorScheme.primary,
                                )
                            }
                            items(snap.exams, key = { it.id }) { exam ->
                                ExamCard(
                                    exam = exam,
                                    nowEpoch = nowEpoch,
                                    onSetAlarm = { viewModel.createExamAlarm(exam, context) },
                                    onShowLive = { viewModel.showExamInLiveIsland(exam, context) },
                                    modifier = Modifier.bellEntrance(index = 1, key = "exam_${exam.id}"),
                                )
                            }
                        }

                        if (snap.unscheduledExams.isNotEmpty()) {
                            item(key = "unscheduled_header") {
                                BellSectionHeader(
                                    title = stringResource(R.string.ui_exams_011),
                                    count = snap.unscheduledExams.size,
                                    accentColor = MaterialTheme.colorScheme.outline,
                                )
                            }
                            item(key = "unscheduled_list") {
                                UnscheduledExamListCard(items = snap.unscheduledExams)
                            }
                        }
                    }
                } else if (!state.refreshing) {
                    item(key = "no_data") {
                        BellCard {
                            BellEmptyState(
                                icon = Icons.AutoMirrored.Filled.EventNote,
                                title = stringResource(R.string.ui_exams_012),
                                subtitle = stringResource(R.string.ui_exams_013),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExamCard(
    exam: ExamItem,
    nowEpoch: Long,
    onSetAlarm: () -> Unit,
    onShowLive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isFinished = exam.endAtEpoch != null && exam.endAtEpoch <= nowEpoch
    val isOngoing = exam.startAtEpoch != null && exam.endAtEpoch != null &&
        nowEpoch in exam.startAtEpoch..exam.endAtEpoch
    val badgeText = when {
        isFinished -> stringResource(R.string.a11y_course_finished)
        isOngoing -> stringResource(R.string.ui_courses_023)
        exam.date != null -> {
            val today = LocalDate.now()
            val examDate = Dates.parse(exam.date)
            when (val days = examDate?.let { ChronoUnit.DAYS.between(today, it) }) {
                0L -> stringResource(R.string.ui_classrooms_023)
                1L -> stringResource(R.string.ui_classrooms_024)
                in 2L..30L -> stringResource(R.string.ui_exams_014, days ?: 0L)
                else -> exam.date
            }
        }
        else -> stringResource(R.string.ui_exams_015)
    }
    val badgeContainer = when {
        isFinished -> MaterialTheme.colorScheme.surfaceContainerHigh
        isOngoing || badgeText == stringResource(R.string.ui_classrooms_023) || badgeText == stringResource(R.string.ui_classrooms_024) -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val badgeContent = when {
        isFinished -> MaterialTheme.colorScheme.onSurfaceVariant
        isOngoing || badgeText == stringResource(R.string.ui_classrooms_023) || badgeText == stringResource(R.string.ui_classrooms_024) -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    BellCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BellPill(
                    text = badgeText,
                    containerColor = badgeContainer,
                    contentColor = badgeContent,
                )
                exam.examType?.takeIf { it.isNotBlank() }?.let { type ->
                    BellPill(
                        text = type,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                exam.courseCode?.takeIf { it.isNotBlank() }?.let { code ->
                    Text(
                        text = code,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text(
                text = exam.courseName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            // 高亮考场与座位号
            val roomText = exam.room?.takeIf { it.isNotBlank() } ?: stringResource(R.string.ui_exams_016)
            val seatText = exam.seatNumber?.takeIf { it.isNotBlank() }
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = roomText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (seatText != null) {
                        BellPill(
                            text = stringResource(R.string.ui_exams_017, seatText),
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val timeDisplay = when {
                    exam.date != null && exam.startTime != null && exam.endTime != null ->
                        "${exam.date} ${exam.startTime}–${exam.endTime}"
                    !exam.rawTimeDesc.isNullOrBlank() -> exam.rawTimeDesc
                    else -> stringResource(R.string.ui_exams_018)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.AccessTime,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = timeDisplay,
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                exam.invigilator?.takeIf { it.isNotBlank() }?.let { teacher ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = stringResource(R.string.ui_exams_019, teacher),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            exam.specialReason?.takeIf { it.isNotBlank() }?.let { reason ->
                Text(
                    text = stringResource(R.string.ui_exams_020, reason),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }

            if (!isFinished && exam.startAtEpoch != null && exam.startAtEpoch > nowEpoch) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onShowLive,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .defaultMinSize(minHeight = 44.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.todo_live_pin_button),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalButton(
                        onClick = onSetAlarm,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .defaultMinSize(minHeight = 44.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.AlarmAdd,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.ui_exams_021),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UnscheduledExamListCard(items: List<UnscheduledExamItem>) {
    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            items.forEachIndexed { index, item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = item.courseName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        val meta = listOfNotNull(
                            item.courseCode,
                            item.teachers.takeIf { it.isNotEmpty() }?.joinToString("、"),
                            item.examName,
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
                    item.credits?.let { cr ->
                        BellPill(
                            text = stringResource(R.string.ui_academic_024, cr),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (index < items.lastIndex) {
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
