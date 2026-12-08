package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.components.BellRenewBanner
import com.acgurl.cucbell.ui.components.BellDetailTopBar
import com.acgurl.cucbell.ui.components.BellStatusBanner
import com.acgurl.cucbell.parsing.AcademicGroupProgress
import com.acgurl.cucbell.parsing.AcademicProgress
import com.acgurl.cucbell.parsing.AcademicNormalizer
import com.acgurl.cucbell.parsing.GpaSummary
import com.acgurl.cucbell.parsing.GradeItem
import com.acgurl.cucbell.parsing.TermGradeGroup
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
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            BellDetailTopBar(
                title = stringResource(R.string.campus_academic_title),
                subtitle = when (state.activeTab) {
                    AcademicTab.GRADES -> state.gradesUpdatedAt
                    AcademicTab.PROGRESS -> state.progressUpdatedAt
                    AcademicTab.PROFILE -> state.studentStatusUpdatedAt
                }?.let { stringResource(R.string.ui_academic_001, Dates.formatLocalDateTime(it)) },
                onBack = onBack,
                actions = {
                    BellRefreshAction(
                        refreshing = state.refreshing,
                        contentDescription = stringResource(R.string.ui_academic_002),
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

                item(key = "segmented_tab") {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val tabs = listOf(
                            AcademicTab.GRADES to stringResource(R.string.ui_academic_003),
                            AcademicTab.PROGRESS to stringResource(R.string.ui_academic_004),
                            AcademicTab.PROFILE to stringResource(R.string.ui_academic_005),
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
                    val failedCount = AcademicNormalizer.countFailedCourses(
                        state.allTermGroups.flatMap { it.grades },
                    )
                    if (state.allTermGroups.size > 1) {
                        item(key = "gpa_trend") {
                            GpaTrendCard(groups = state.allTermGroups, failedCount = failedCount)
                        }
                    }
                    item(key = "gpa_hero") {
                        GpaHeroCard(
                            summary = if (state.selectedTerm != null || state.searchQuery.isNotBlank()) {
                                state.filteredSummary
                            } else {
                                state.overallSummary
                            },
                            scopeLabel = state.selectedTerm ?: stringResource(R.string.ui_academic_006),
                        )
                    }

                    if (state.availableTerms.isNotEmpty()) {
                        item(key = "grade_term_filter") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item(key = "all_terms") {
                                    FilterChip(
                                        selected = state.selectedTerm == null,
                                        onClick = { viewModel.selectTerm(null) },
                                        label = { Text(stringResource(R.string.ui_academic_007)) },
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
                            placeholder = { Text(stringResource(R.string.ui_academic_008)) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (state.searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                        Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.ui_academic_009))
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
                                    title = stringResource(R.string.ui_academic_010),
                                    subtitle = stringResource(R.string.ui_academic_011),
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
                                    title = if (state.refreshing) stringResource(R.string.ui_academic_012) else stringResource(R.string.ui_academic_013),
                                    subtitle = stringResource(R.string.ui_academic_014),
                                )
                            }
                        }
                    } else {
                        item(key = "progress_hero") {
                            ProgressHeroCard(progress = progress)
                        }
                        item(key = "groups_hdr") {
                            BellSectionHeader(
                                title = stringResource(R.string.ui_academic_015),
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
                                    title = if (state.refreshing) stringResource(R.string.ui_academic_016) else stringResource(R.string.ui_academic_017),
                                    subtitle = stringResource(R.string.ui_academic_018),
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
private fun GpaTrendCard(groups: List<TermGradeGroup>, failedCount: Int) {
    BellCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.School,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.academic_gpa_trend_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.academic_gpa_trend_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (failedCount > 0) {
                    BellPill(
                        text = stringResource(R.string.academic_failed_count, failedCount),
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }

            groups.sortedBy { it.termCode }.takeLast(8).forEach { group ->
                val gpa = group.summary.gpa ?: return@forEach
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = group.termCode,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(92.dp),
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((gpa / 5.0).toFloat().coerceIn(0.02f, 1f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(5.dp))
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                    Text(
                        text = "%.2f".format(Locale.US, gpa),
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(44.dp),
                    )
                }
            }
        }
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
                    text = stringResource(R.string.ui_academic_019, summary.passedCount, summary.courseCount),
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MetricCol(
                    label = stringResource(R.string.ui_academic_020),
                    value = summary.gpa?.let { "%.3f".format(Locale.US, it) } ?: "--",
                    modifier = Modifier.weight(1f),
                )
                MetricCol(
                    label = stringResource(R.string.ui_academic_021),
                    value = summary.weightedAverageScore?.let { "%.1f".format(Locale.US, it) } ?: "--",
                    modifier = Modifier.weight(1f),
                )
                MetricCol(
                    label = stringResource(R.string.ui_academic_022),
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
                                    text = stringResource(R.string.ui_academic_023),
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        val meta = listOfNotNull(
                            item.credits?.let { stringResource(R.string.ui_academic_024, formatCredit(it)) },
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
                                text = stringResource(R.string.ui_academic_025, "%.2f".format(Locale.US, gp)),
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
                text = progress.programName ?: stringResource(R.string.ui_academic_026),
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
                    text = stringResource(R.string.ui_academic_027),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                    modifier = Modifier.padding(bottom = 3.dp),
                )
                Spacer(modifier = Modifier.weight(1f))
                if (progress.selectedCredits > 0.0) {
                    BellPill(
                        text = stringResource(R.string.ui_academic_028, formatCredit(progress.selectedCredits)),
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
                        text = stringResource(R.string.ui_academic_029),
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
                        text = stringResource(R.string.ui_academic_030, formatCredit(remain)),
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
                    text = labels.ifBlank { stringResource(R.string.ui_academic_031) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val rightText = buildString {
                    append(stringResource(R.string.ui_academic_032)).append(formatCredit(group.completedCredits))
                    if (group.selectedCredits > 0.0) {
                        append(stringResource(R.string.ui_academic_033)).append(formatCredit(group.selectedCredits))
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
                            title = stringResource(R.string.ui_academic_034),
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
                    text = stringResource(R.string.ui_academic_024, formatCredit(cr)),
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
        stringResource(R.string.ui_academic_035) to status.studentId,
        stringResource(R.string.ui_academic_036) to status.name,
        stringResource(R.string.ui_academic_037) to status.college,
        stringResource(R.string.ui_academic_038) to status.major,
        stringResource(R.string.ui_academic_039) to status.className,
        stringResource(R.string.ui_academic_040) to status.grade,
        stringResource(R.string.ui_academic_041) to status.level,
        stringResource(R.string.ui_academic_042) to status.enrollDate,
        stringResource(R.string.ui_academic_043) to status.expectedGraduationDate,
        stringResource(R.string.ui_academic_044) to status.campus,
        stringResource(R.string.ui_academic_045) to status.politicalStatus,
    ).filter { (_, value) -> !value.isNullOrBlank() }

    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            Text(
                text = stringResource(R.string.ui_academic_046),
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
