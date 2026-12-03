package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AlarmAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.ExamItem
import com.acgurl.cucbell.parsing.UnscheduledExamItem
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellKpiTile
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellSectionHeader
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
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val snap = state.examSnapshot
    val nowEpoch = System.currentTimeMillis()

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.campus_exams_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        val sub = snap?.examBatchName?.takeIf { it.isNotBlank() }
                            ?: state.selectedTermCode
                            ?: "本科教务考试安排"
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.refresh() },
                        enabled = !state.refreshing,
                    ) {
                        if (state.refreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(imageVector = Icons.Default.Refresh, contentDescription = "刷新考试安排")
                        }
                    }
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
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(imageVector = Icons.Default.Warning, contentDescription = null)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.home_renew_banner),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = onNeedsRenew,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text(text = stringResource(R.string.home_renew_action), fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                if (!state.statusMessage.isNullOrBlank()) {
                    item(key = "status_msg") {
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
                                title = "已排考试",
                                value = "${snap.scheduledCount}",
                                subtitle = nearest?.let {
                                    "最近：${it.courseName}"
                                } ?: "暂无待考场次",
                                icon = Icons.AutoMirrored.Filled.EventNote,
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            BellKpiTile(
                                title = "未排考科目",
                                value = "${snap.unscheduledCount}",
                                subtitle = nearest?.startAtEpoch?.let { Dates.formatRelativeRemaining(it, nowEpoch) }
                                    ?: "以教务实时排考为准",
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
                                    title = "本学期暂无考试安排",
                                    subtitle = "可切换上方学期或下拉刷新获取最新排考信息",
                                )
                            }
                        }
                    } else {
                        if (snap.exams.isNotEmpty()) {
                            item(key = "scheduled_header") {
                                BellSectionHeader(
                                    title = "已排考场次",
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
                                )
                            }
                        }

                        if (snap.unscheduledExams.isNotEmpty()) {
                            item(key = "unscheduled_header") {
                                BellSectionHeader(
                                    title = "未安排考试任务",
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
                                title = "暂无考试缓存",
                                subtitle = "下拉刷新即可从本科教务拉取考试安排",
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
) {
    val isFinished = exam.endAtEpoch != null && exam.endAtEpoch <= nowEpoch
    val isOngoing = exam.startAtEpoch != null && exam.endAtEpoch != null &&
        nowEpoch in exam.startAtEpoch..exam.endAtEpoch
    val badgeText = when {
        isFinished -> "已结束"
        isOngoing -> "进行中"
        exam.date != null -> {
            val today = LocalDate.now()
            val examDate = Dates.parse(exam.date)
            when (val days = examDate?.let { ChronoUnit.DAYS.between(today, it) }) {
                0L -> "今天"
                1L -> "明天"
                in 2L..30L -> "${days}天后"
                else -> exam.date
            }
        }
        else -> "已排考"
    }
    val badgeContainer = when {
        isFinished -> MaterialTheme.colorScheme.surfaceContainerHigh
        isOngoing || badgeText == "今天" || badgeText == "明天" -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val badgeContent = when {
        isFinished -> MaterialTheme.colorScheme.onSurfaceVariant
        isOngoing || badgeText == "今天" || badgeText == "明天" -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    BellCard {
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
            val roomText = exam.room?.takeIf { it.isNotBlank() } ?: "考场待定"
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
                            text = "座位 $seatText",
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
                    else -> "时间待定"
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
                            text = "主考：$teacher",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            exam.specialReason?.takeIf { it.isNotBlank() }?.let { reason ->
                Text(
                    text = "备注：$reason",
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
                            text = "实况小窗",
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
                            text = "考前闹钟",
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
                            text = "${cr} 学分",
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
