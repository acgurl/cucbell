package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.ui.components.BellRenewBanner
import com.acgurl.cucbell.ui.components.BellDetailTopBar
import com.acgurl.cucbell.ui.components.BellStatusBanner
import com.acgurl.cucbell.parsing.LmsBulletin
import com.acgurl.cucbell.parsing.LmsCourse
import com.acgurl.cucbell.parsing.LmsCourseDetail
import com.acgurl.cucbell.parsing.LmsModule
import com.acgurl.cucbell.parsing.LmsScoreCalculator
import com.acgurl.cucbell.parsing.LmsScoreGroup
import com.acgurl.cucbell.parsing.LmsScoreItem
import com.acgurl.cucbell.parsing.formatCompletionRate
import com.acgurl.cucbell.parsing.formatScorePercentage
import com.acgurl.cucbell.parsing.formatScoreValue
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellHeroSurface
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.util.Dates
import androidx.compose.ui.res.stringResource
import com.acgurl.cucbell.R

/**
 * 畅课课程页：我的课程列表 + 单课成绩构成 / 课程公告 / 章节（BottomSheet，按需加载）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoursesScreen(
    onBack: () -> Unit,
    onNeedsRenew: () -> Unit,
    viewModel: CoursesViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            BellDetailTopBar(
                title = stringResource(R.string.ui_campus_031),
                subtitle = state.updatedAt?.let { stringResource(R.string.ui_academic_001, Dates.formatLocalDateTime(it)) },
                onBack = onBack,
                actions = {
                    BellRefreshAction(
                        refreshing = state.refreshing,
                        contentDescription = stringResource(R.string.ui_courses_001),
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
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

                if (state.availableSemesters.size > 1) {
                    item(key = "semester_filter") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item(key = "all_semesters") {
                                FilterChip(
                                    selected = state.selectedSemesterId == null,
                                    onClick = { viewModel.selectSemester(null) },
                                    label = { Text(stringResource(R.string.ui_academic_007)) },
                                )
                            }
                            items(state.availableSemesters, key = { it.first }) { (id, name) ->
                                FilterChip(
                                    selected = state.selectedSemesterId == id,
                                    onClick = { viewModel.selectSemester(id) },
                                    label = {
                                        Text(
                                            text = name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                if (state.courses.isEmpty()) {
                    item(key = "courses_empty") {
                        BellCard {
                            BellEmptyState(
                                icon = Icons.Default.School,
                                title = if (state.refreshing) stringResource(R.string.ui_courses_002) else stringResource(R.string.ui_courses_003),
                                subtitle = stringResource(R.string.ui_courses_004),
                            )
                        }
                    }
                } else {
                    items(state.courses, key = { it.id }) { course ->
                        CourseRowCard(
                            course = course,
                            onClick = { viewModel.openCourse(course) },
                            modifier = Modifier.bellEntrance(index = 1, key = "lms_course_${course.id}"),
                        )
                    }
                }
            }
        }
    }

    state.selectedCourse?.let { course ->
        CourseDetailSheet(
            course = course,
            loadState = state.detailLoadState,
            activeTab = state.activeTab,
            onSelectTab = viewModel::selectTab,
            onOpenInBrowser = { viewModel.openCourseInBrowser(course, context) },
            onDismiss = viewModel::closeCourseDetail,
            onNeedsRenew = onNeedsRenew,
        )
    }
}

@Composable
private fun CourseRowCard(
    course: LmsCourse,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(onClick = onClick, modifier = modifier) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = course.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (course.compulsory) {
                    BellPill(
                        text = stringResource(R.string.ui_courses_005),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            val meta = listOfNotNull(
                course.code,
                course.credit?.let { stringResource(R.string.ui_academic_024, formatScoreValue(it) ?: "null") },
                course.department,
                course.semesterName,
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CourseDetailSheet(
    course: LmsCourse,
    loadState: CourseDetailLoadState,
    activeTab: CourseTab,
    onSelectTab: (CourseTab) -> Unit,
    onOpenInBrowser: () -> Unit,
    onDismiss: () -> Unit,
    onNeedsRenew: () -> Unit,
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
                text = course.name,
                style = MaterialTheme.typography.titleLarge,
            )
            val meta = listOfNotNull(
                course.code,
                course.credit?.let { stringResource(R.string.ui_academic_024, formatScoreValue(it) ?: "null") },
                course.semesterName,
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when (loadState) {
                is CourseDetailLoadState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                is CourseDetailLoadState.Error -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = loadState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        if (loadState.sessionExpired) {
                            OutlinedButton(
                                onClick = onNeedsRenew,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(stringResource(R.string.ui_courses_006))
                            }
                        }
                    }
                }

                is CourseDetailLoadState.Loaded -> {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val tabs = listOf(
                            CourseTab.SCORES to stringResource(R.string.ui_courses_007),
                            CourseTab.BULLETINS to stringResource(R.string.ui_courses_008),
                            CourseTab.MODULES to stringResource(R.string.ui_courses_009),
                        )
                        tabs.forEachIndexed { index, (tab, label) ->
                            SegmentedButton(
                                selected = activeTab == tab,
                                onClick = { onSelectTab(tab) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
                            ) {
                                Text(text = label, maxLines = 1)
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        when (activeTab) {
                            CourseTab.SCORES -> CourseScoresTab(detail = loadState.detail)
                            CourseTab.BULLETINS -> CourseBulletinsTab(bulletins = loadState.detail.bulletins)
                            CourseTab.MODULES -> CourseModulesTab(modules = loadState.detail.modules)
                        }
                        if (loadState.detail.sectionErrors.isNotEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.ui_courses_010, loadState.detail.sectionErrors.joinToString("；")),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    if (!course.url.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = onOpenInBrowser,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.ui_courses_011))
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CourseScoresTab(detail: LmsCourseDetail) {
    val score = detail.score
    val video = detail.videoScore
    if (score == null && detail.scoreItems.isEmpty() && detail.scoreGroups.isEmpty() && video == null) {
        Text(
            text = stringResource(R.string.ui_courses_012),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        return
    }

    if (score != null) {
        BellHeroSurface(shape = RoundedCornerShape(20.dp)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.ui_courses_013),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    BellPill(
                        text = if (score.published) stringResource(R.string.ui_courses_014) else stringResource(R.string.ui_courses_015),
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Text(
                    text = formatScoreValue(score.totalScore) ?: "--",
                    style = MaterialTheme.typography.headlineMedium.tabular(),
                    fontWeight = FontWeight.Bold,
                )
                val extra = buildList {
                    score.bonus?.let { add(stringResource(R.string.ui_courses_016, formatScoreValue(it) ?: "null")) }
                    video?.completeRate?.let { add(stringResource(R.string.ui_courses_017, formatCompletionRate(it) ?: "null")) }
                    video?.score?.let { add(stringResource(R.string.ui_courses_018, formatScoreValue(it) ?: "null")) }
                }.joinToString(" · ")
                if (extra.isNotBlank()) {
                    Text(
                        text = extra,
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    )
                }
            }
        }
    }

    if (detail.scoreItems.isNotEmpty()) {
        ScoreItemListCard(title = stringResource(R.string.ui_courses_019), items = detail.scoreItems)
    }
    detail.scoreGroups.forEach { group ->
        ScoreGroupCard(group = group)
    }

    // 平铺成绩项缺失时用分组里的项估算；两者都没有就整张预估卡不出现
    val forecastItems = detail.scoreItems.ifEmpty { detail.scoreGroups.flatMap { it.items } }
    ScoreForecastCard(items = forecastItems, currentScore = score?.totalScore)
}

/**
 * 成绩预估卡：还剩多少权重没出分、想拿目标分剩余项平均要考多少。
 * 目标分数是本地选择，不写回任何上游。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScoreForecastCard(items: List<LmsScoreItem>, currentScore: Double?) {
    var target by remember { mutableStateOf(DEFAULT_TARGET_SCORE) }
    val forecast = remember(items, currentScore, target) {
        LmsScoreCalculator.forecast(items, currentScore, target)
    } ?: return

    BellCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.ui_courses_032),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                BellPill(
                    text = stringResource(R.string.ui_courses_033, formatScorePercentage(forecast.remainingWeightPercent) ?: "0"),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in TARGET_SCORE_OPTIONS) {
                    FilterChip(
                        selected = target == option,
                        onClick = { target = option },
                        label = {
                            Text(
                                text = stringResource(R.string.ui_courses_038, formatScoreValue(option) ?: "0"),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        },
                    )
                }
            }

            Text(
                text = when {
                    forecast.targetReached -> stringResource(R.string.ui_courses_035)
                    forecast.requiredAveragePercent == null -> stringResource(
                        R.string.ui_courses_036,
                        formatScoreValue(forecast.maxReachableScore) ?: "--",
                    )
                    forecast.maxReachable -> stringResource(
                        R.string.ui_courses_034,
                        formatScoreValue(target) ?: "--",
                        formatScoreValue(forecast.requiredAveragePercent) ?: "--",
                    )
                    else -> stringResource(
                        R.string.ui_courses_037,
                        formatScoreValue(forecast.maxReachableScore) ?: "--",
                    )
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (forecast.targetReached || forecast.maxReachable) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
    }
}

private const val DEFAULT_TARGET_SCORE = 90.0
private val TARGET_SCORE_OPTIONS = listOf(60.0, 75.0, 85.0, 90.0)

@Composable
private fun ScoreItemListCard(title: String, items: List<LmsScoreItem>) {
    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
            items.forEachIndexed { index, item ->
                ScoreItemRow(item = item)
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

@Composable
private fun ScoreGroupCard(group: LmsScoreGroup) {
    ScoreItemListCard(
        title = listOfNotNull(group.name, formatScorePercentage(group.percentage)?.let { stringResource(R.string.ui_courses_020, it) })
            .joinToString(" · "),
        items = group.items,
    )
}

@Composable
private fun ScoreItemRow(item: LmsScoreItem) {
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
                text = item.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                item.type,
                formatScorePercentage(item.percentage)?.let { stringResource(R.string.ui_courses_020, it) },
                item.weight?.let { stringResource(R.string.ui_courses_021, formatScoreValue(it) ?: "null") },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        BellPill(
            text = when {
                item.scored -> stringResource(R.string.ui_courses_022)
                item.inProgress -> stringResource(R.string.ui_courses_023)
                else -> stringResource(R.string.ui_courses_024)
            },
            containerColor = when {
                item.scored -> MaterialTheme.colorScheme.primaryContainer
                item.inProgress -> MaterialTheme.colorScheme.tertiaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = when {
                item.scored -> MaterialTheme.colorScheme.onPrimaryContainer
                item.inProgress -> MaterialTheme.colorScheme.onTertiaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun CourseBulletinsTab(bulletins: List<LmsBulletin>) {
    if (bulletins.isEmpty()) {
        Text(
            text = stringResource(R.string.ui_courses_025),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        return
    }
    bulletins.forEach { bulletin ->
        BellCard {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = bulletin.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                val timeText = bulletinTimeText(bulletin)
                if (timeText.isNotBlank()) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (bulletin.content.isNotBlank()) {
                    Text(
                        text = bulletin.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (bulletin.uploadCount > 0) {
                    BellPill(
                        text = stringResource(R.string.ui_courses_026, bulletin.uploadCount),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CourseModulesTab(modules: List<LmsModule>) {
    val visible = modules.filterNot { it.hidden }
    if (visible.isEmpty()) {
        Text(
            text = stringResource(R.string.ui_courses_027),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        return
    }
    visible.forEach { module ->
        BellCard {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = module.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                module.syllabuses.forEach { syllabus ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = syllabus.summary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        val meta = listOfNotNull(
                            syllabus.teachingType,
                            syllabus.teachingWeek?.let { stringResource(R.string.ui_courses_028, it) },
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun bulletinTimeText(bulletin: LmsBulletin): String {
    val raw = bulletin.createdAt ?: bulletin.startTime
    val epoch = Dates.parseUtcInstant(raw)
    return when {
        epoch != null -> Dates.formatLocalDateTime(epoch.toEpochMilli())
        !raw.isNullOrBlank() -> raw
        else -> ""
    }
}
