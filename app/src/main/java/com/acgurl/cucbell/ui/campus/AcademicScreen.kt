package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.AcademicGroupProgress
import com.acgurl.cucbell.parsing.AcademicProgress
import com.acgurl.cucbell.parsing.GpaSummary
import com.acgurl.cucbell.parsing.GradeItem
import com.acgurl.cucbell.parsing.ProgramCourse
import com.acgurl.cucbell.parsing.StudentStatus
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellHeroSurface
import com.acgurl.cucbell.ui.components.bellAnimatedProgress
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.util.Dates
import java.util.Locale

/**
 * 成绩与学业进度详情页（分段切换「成绩与 GPA」/「学业进度」）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AcademicScreen(
    onBack: () -> Unit,
    onNeedsRenew: () -> Unit,
    viewModel: AcademicViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()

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
                            text = stringResource(R.string.campus_academic_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        val stamp = when (state.activeTab) {
                            AcademicTab.GRADES -> state.gradesUpdatedAt
                            AcademicTab.PROGRESS -> state.progressUpdatedAt
                            AcademicTab.PROFILE -> state.studentStatusUpdatedAt
                        }
                        stamp?.let {
                            Text(
                                text = "更新于 ${Dates.formatLocalDateTime(it)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    BellRefreshAction(
                        refreshing = state.refreshing,
                        contentDescription = "刷新学业数据",
                        onClick = viewModel::refresh,
                    )
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = viewModel::refresh,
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

                item(key = "segmented_tab") {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val tabs = listOf(
                            AcademicTab.GRADES to "成绩与 GPA",
                            AcademicTab.PROGRESS to "学业进度",
                            AcademicTab.PROFILE to "学籍信息",
                        )
                        tabs.forEachIndexed { index, (tab, label) ->
                            SegmentedButton(
                                selected = state.activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
                            ) {
                                Text(text = label, maxLines = 1)
                            }
                        }
                    }
                }

                if (state.activeTab == AcademicTab.GRADES) {
                    item(key = "gpa_hero") {
                        GpaHeroCard(
                            summary = if (state.selectedTerm != null || state.searchQuery.isNotBlank()) {
                                state.filteredSummary
                            } else {
                                state.overallSummary
                            },
                            scopeLabel = state.selectedTerm ?: "全部学期累计",
                        )
                    }

                    if (state.availableTerms.isNotEmpty()) {
                        item(key = "grade_term_filter") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item(key = "all_terms") {
                                    FilterChip(
                                        selected = state.selectedTerm == null,
                                        onClick = { viewModel.selectTerm(null) },
                                        label = { Text("全部学期") },
                                    )
                                }
                                items(state.availableTerms, key = { it }) { term ->
                                    FilterChip(
                                        selected = state.selectedTerm == term,
                                        onClick = { viewModel.selectTerm(term) },
                                        label = { Text(term, style = MaterialTheme.typography.labelMedium.tabular()) },
                                    )
                                }
                            }
                        }
                    }

                    item(key = "grade_search") {
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = viewModel::updateSearchQuery,
                            placeholder = { Text("搜索课程名称或课程号") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (state.searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                        Icon(Icons.Default.Clear, contentDescription = "清除搜索")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (state.termGroups.isEmpty() && !state.refreshing) {
                        item(key = "grades_empty") {
                            BellCard {
                                BellEmptyState(
                                    icon = Icons.Default.School,
                                    title = "暂无成绩记录",
                                    subtitle = "下拉刷新即可从本科教务拉取全部成绩",
                                )
                            }
                        }
                    } else {
                        for (group in state.termGroups) {
                            item(key = "term_hdr_${group.termCode}") {
                                val gpaTxt = group.summary.gpa?.let { "GPA %.2f".format(Locale.US, it) }
                                BellSectionHeader(
                                    title = if (gpaTxt != null) "${group.termCode} · $gpaTxt" else group.termCode,
                                    count = group.grades.size,
                                    accentColor = MaterialTheme.colorScheme.primary,
                                )
                            }
                            item(key = "term_card_${group.termCode}") {
                                TermGradeListCard(grades = group.grades)
                            }
                        }
                    }
                } else if (state.activeTab == AcademicTab.PROGRESS) {
                    val progress = state.progress
                    if (progress == null) {
                        item(key = "progress_empty") {
                            BellCard {
                                BellEmptyState(
                                    icon = Icons.Default.School,
                                    title = if (state.refreshing) "正在拉取培养方案进度…" else "暂无学业完成情况",
                                    subtitle = "下拉刷新即可查看各课组学分完成度",
                                )
                            }
                        }
                    } else {
                        item(key = "progress_hero") {
                            ProgressHeroCard(progress = progress)
                        }
                        item(key = "groups_hdr") {
                            BellSectionHeader(
                                title = "培养方案课组（点击查看课程清单）",
                                count = progress.groups.size,
                                accentColor = MaterialTheme.colorScheme.primary,
                            )
                        }
                        items(progress.groups, key = { it.groupId }) { group ->
                            GroupProgressCard(
                                group = group,
                                onClick = { viewModel.openGroupCourses(group) },
                            )
                        }
                    }
                } else {
                    val status = state.studentStatus
                    if (status == null) {
                        item(key = "profile_empty") {
                            BellCard {
                                BellEmptyState(
                                    icon = Icons.Default.School,
                                    title = if (state.refreshing) "正在拉取学籍信息…" else "暂无学籍信息",
                                    subtitle = "下拉刷新即可从本科教务拉取学籍基本信息",
                                )
                            }
                        }
                    } else {
                        item(key = "profile_card") {
                            StudentStatusCard(status = status)
                        }
                    }
                }
            }
        }
    }

    state.selectedGroup?.let { group ->
        GroupCoursesSheet(
            group = group,
            loadState = state.groupCoursesState,
            onDismiss = viewModel::closeGroupCourses,
        )
    }
}

@Composable
private fun GpaHeroCard(summary: GpaSummary, scopeLabel: String) {
    BellHeroSurface(shape = RoundedCornerShape(22.dp)) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = scopeLabel,
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                )
                BellPill(
                    text = "通过 ${summary.passedCount} / ${summary.courseCount} 门",
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MetricCol(
                    label = "加权绩点",
                    value = summary.gpa?.let { "%.3f".format(Locale.US, it) } ?: "--",
                    modifier = Modifier.weight(1f),
                )
                MetricCol(
                    label = "加权均分",
                    value = summary.weightedAverageScore?.let { "%.1f".format(Locale.US, it) } ?: "--",
                    modifier = Modifier.weight(1f),
                )
                MetricCol(
                    label = "已获学分",
                    value = formatCredit(summary.earnedCredits),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MetricCol(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall.tabular(),
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun TermGradeListCard(grades: List<GradeItem>) {
    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            grades.forEachIndexed { index, item ->
                val failed = item.isPassed == false
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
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
                            Text(
                                text = item.courseName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (item.isValid == false) {
                                BellPill(
                                    text = "无效",
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        val meta = listOfNotNull(
                            item.credits?.let { "${formatCredit(it)} 学分" },
                            item.nature,
                            item.category,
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
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = item.scoreText ?: "--",
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                        item.gradePoint?.let { gp ->
                            Text(
                                text = "绩点 ${"%.2f".format(Locale.US, gp)}",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (index < grades.lastIndex) {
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

@Composable
private fun ProgressHeroCard(progress: AcademicProgress) {
    val ratio = if (progress.requiredCredits > 0.0) {
        (progress.completedCredits / progress.requiredCredits).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    BellHeroSurface(shape = RoundedCornerShape(22.dp)) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = progress.programName ?: "培养方案完成情况",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "${formatCredit(progress.completedCredits)} / ${formatCredit(progress.requiredCredits)}",
                    style = MaterialTheme.typography.headlineSmall.tabular(),
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "已修 / 要求学分",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                    modifier = Modifier.padding(bottom = 3.dp),
                )
                Spacer(modifier = Modifier.weight(1f))
                if (progress.selectedCredits > 0.0) {
                    BellPill(
                        text = "在修 ${formatCredit(progress.selectedCredits)}",
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            val animated = bellAnimatedProgress(ratio)
            LinearProgressIndicator(
                progress = { animated },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp)),
                trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.35f),
            )
        }
    }
}

@Composable
private fun GroupProgressCard(
    group: AcademicGroupProgress,
    onClick: () -> Unit,
) {
    val ratio = if (group.requiredCredits > 0.0) {
        (group.completedCredits / group.requiredCredits).toFloat().coerceIn(0f, 1f)
    } else if (group.passed) {
        1f
    } else {
        0f
    }
    BellCard(onClick = onClick) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = group.groupName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (group.passed) {
                    BellPill(
                        text = "已通过",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                            )
                        },
                    )
                } else {
                    val remain = (group.requiredCredits - group.completedCredits).coerceAtLeast(0.0)
                    BellPill(
                        text = "差 ${formatCredit(remain)} 学分",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
            val animated = bellAnimatedProgress(ratio)
            LinearProgressIndicator(
                progress = { animated },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp)),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val labels = listOfNotNull(group.groupTypeLabel, group.categoryLabel).joinToString(" · ")
                Text(
                    text = labels.ifBlank { "课组要求" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val rightText = buildString {
                    append("已修 ").append(formatCredit(group.completedCredits))
                    if (group.selectedCredits > 0.0) {
                        append(" · 在修 ").append(formatCredit(group.selectedCredits))
                    }
                    append(" / ").append(formatCredit(group.requiredCredits))
                }
                Text(
                    text = rightText,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupCoursesSheet(
    group: AcademicGroupProgress,
    loadState: ProgramCoursesLoadState,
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
                text = group.groupName,
                style = MaterialTheme.typography.titleLarge,
            )
            when (loadState) {
                is ProgramCoursesLoadState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                is ProgramCoursesLoadState.Error -> {
                    Text(
                        text = loadState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
                is ProgramCoursesLoadState.Loaded -> {
                    if (loadState.courses.isEmpty()) {
                        BellEmptyState(
                            icon = Icons.Default.School,
                            title = "该课组暂无具体课程列表",
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(loadState.courses, key = { "${it.courseCode}_${it.courseName}" }) { course ->
                                ProgramCourseRow(course)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgramCourseRow(course: ProgramCourse) {
    BellCard(shape = RoundedCornerShape(14.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = course.courseName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                val meta = listOfNotNull(
                    course.courseCode,
                    course.termDisplay,
                    course.nature,
                    course.department,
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
                    text = "${formatCredit(cr)} 学分",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StudentStatusCard(status: StudentStatus) {
    val rows = listOf(
        "学号" to status.studentId,
        "姓名" to status.name,
        "院系" to status.college,
        "专业" to status.major,
        "班级" to status.className,
        "年级" to status.grade,
        "培养层次" to status.level,
        "入学日期" to status.enrollDate,
        "预计毕业" to status.expectedGraduationDate,
        "校区" to status.campus,
        "政治面貌" to status.politicalStatus,
    ).filter { (_, value) -> !value.isNullOrBlank() }

    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            Text(
                text = "学籍基本信息",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
            rows.forEachIndexed { index, (label, value) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(76.dp),
                    )
                    Text(
                        text = value.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (index < rows.lastIndex) {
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

private fun formatCredit(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else "%.1f".format(Locale.US, value)
