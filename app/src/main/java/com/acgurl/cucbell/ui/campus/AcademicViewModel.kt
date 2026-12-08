package com.acgurl.cucbell.ui.campus

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.AcademicGroupProgress
import com.acgurl.cucbell.parsing.AcademicNormalizer
import com.acgurl.cucbell.parsing.AcademicProgress
import com.acgurl.cucbell.parsing.GpaSummary
import com.acgurl.cucbell.parsing.ProgramCourse
import com.acgurl.cucbell.parsing.StudentStatus
import com.acgurl.cucbell.parsing.TermGradeGroup
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

enum class AcademicTab {
    GRADES,
    PROGRESS,
    PROFILE,
}

sealed interface ProgramCoursesLoadState {
    data object Loading : ProgramCoursesLoadState
    data class Loaded(val courses: List<ProgramCourse>) : ProgramCoursesLoadState
    data class Error(val message: String, val sessionExpired: Boolean = false) : ProgramCoursesLoadState
}

/**
 * 成绩与学业进度 ViewModel（聚合 cjcx 成绩 GPA 与 xywccx/jwpubapp 培养方案进度）。
 */
class AcademicViewModel(application: Application) : AndroidViewModel(application) {

    data class AcademicUiState(
        val activeTab: AcademicTab = AcademicTab.GRADES,
        val refreshing: Boolean = false,
        val casNeedsRenew: Boolean = false,
        val statusMessage: String? = null,
        val gradesUpdatedAt: Long? = null,
        val availableTerms: List<String> = emptyList(),
        val selectedTerm: String? = null,
        val searchQuery: String = "",
        val overallSummary: GpaSummary = GpaSummary(),
        val filteredSummary: GpaSummary = GpaSummary(),
        val termGroups: List<TermGradeGroup> = emptyList(),
        val allTermGroups: List<TermGradeGroup> = emptyList(),
        val progress: AcademicProgress? = null,
        val progressUpdatedAt: Long? = null,
        val studentStatus: StudentStatus? = null,
        val studentStatusUpdatedAt: Long? = null,
        val selectedGroup: AcademicGroupProgress? = null,
        val groupCoursesState: ProgramCoursesLoadState = ProgramCoursesLoadState.Loading,
    )

    private val activeTabState = MutableStateFlow(AcademicTab.GRADES)
    private val refreshingState = MutableStateFlow(false)
    private val statusMessageState = MutableStateFlow<String?>(null)
    private val selectedTermState = MutableStateFlow<String?>(null)
    private val searchQueryState = MutableStateFlow("")
    private val selectedGroupState = MutableStateFlow<AcademicGroupProgress?>(null)
    private val groupCoursesState = MutableStateFlow<ProgramCoursesLoadState>(ProgramCoursesLoadState.Loading)

    private val repo = AppGraph.academicRepository

    private data class FilterState(
        val tab: AcademicTab,
        val refreshing: Boolean,
        val statusMessage: String?,
        val selectedTerm: String?,
        val searchQuery: String,
    )

    private val filterFlow = combine(
        activeTabState,
        refreshingState,
        statusMessageState,
        selectedTermState,
        searchQueryState,
    ) { tab, refreshing, msg, term, query ->
        FilterState(tab, refreshing, msg, term, query)
    }

    val uiState: StateFlow<AcademicUiState> = combine(
        repo.snapshot,
        filterFlow,
        selectedGroupState,
        groupCoursesState,
    ) { snap, filter, selectedGroup, coursesLoad ->
        val allGrades = snap.grades
        val availableTerms = allGrades.map { it.termCode }.distinct().sortedDescending()
        val effectiveTerm = filter.selectedTerm?.takeIf { it in availableTerms }
        val query = filter.searchQuery.trim()
        val filteredGrades = allGrades.filter { item ->
            val termOk = effectiveTerm == null || item.termCode == effectiveTerm
            val queryOk = query.isEmpty() ||
                item.courseName.contains(query, ignoreCase = true) ||
                item.courseCode.orEmpty().contains(query, ignoreCase = true)
            termOk && queryOk
        }

        AcademicUiState(
            activeTab = filter.tab,
            refreshing = filter.refreshing,
            casNeedsRenew = snap.casNeedsRenew,
            statusMessage = filter.statusMessage,
            gradesUpdatedAt = snap.gradesUpdatedAt,
            availableTerms = availableTerms,
            selectedTerm = effectiveTerm,
            searchQuery = filter.searchQuery,
            overallSummary = AcademicNormalizer.computeGpaSummary(allGrades),
            filteredSummary = AcademicNormalizer.computeGpaSummary(filteredGrades),
            termGroups = AcademicNormalizer.groupGradesByTerm(filteredGrades),
            allTermGroups = AcademicNormalizer.groupGradesByTerm(allGrades),
            progress = snap.progress,
            progressUpdatedAt = snap.progressUpdatedAt,
            studentStatus = snap.studentStatus,
            studentStatusUpdatedAt = snap.studentStatusUpdatedAt,
            selectedGroup = selectedGroup,
            groupCoursesState = coursesLoad,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AcademicUiState(),
    )

    init {
        viewModelScope.launch {
            repo.ensureLoaded()
            val snap = repo.snapshot.value
            if (snap.grades.isEmpty() || snap.progress == null) {
                refresh()
            }
        }
    }

    fun selectTab(tab: AcademicTab) {
        activeTabState.value = tab
        if (tab == AcademicTab.PROGRESS && repo.snapshot.value.progress == null && !refreshingState.value) {
            refreshProgressOnly()
        }
        if (tab == AcademicTab.PROFILE && repo.snapshot.value.studentStatus == null && !refreshingState.value) {
            refreshStatusOnly()
        }
    }

    fun selectTerm(termCode: String?) {
        selectedTermState.value = termCode
    }

    fun updateSearchQuery(query: String) {
        searchQueryState.value = query
    }

    fun refresh() {
        if (refreshingState.value) return
        viewModelScope.launch {
            refreshingState.value = true
            statusMessageState.value = null
            val errors = mutableListOf<String>()
            coroutineScope {
                val gradesJob = async { runCatching { repo.refreshGrades() } }
                val progressJob = async { runCatching { repo.refreshProgress() } }
                val statusJob = async { runCatching { repo.refreshStudentStatus() } }
                gradesJob.await().onFailure { err ->
                    errors.add(appString(R.string.ui_academic_048, err.message ?: appString(R.string.ui_academic_047)))
                }
                progressJob.await().onFailure { err ->
                    errors.add(appString(R.string.ui_academic_049, err.message ?: appString(R.string.ui_academic_047)))
                }
                statusJob.await().onFailure { err ->
                    errors.add(appString(R.string.ui_academic_050, err.message ?: appString(R.string.ui_academic_047)))
                }
            }
            if (errors.isNotEmpty()) {
                statusMessageState.value = errors.joinToString("；")
            }
            refreshingState.value = false
        }
    }

    private fun refreshProgressOnly() {
        if (refreshingState.value) return
        viewModelScope.launch {
            refreshingState.value = true
            runCatching { repo.refreshProgress() }
                .onFailure { err ->
                    statusMessageState.value = appString(R.string.ui_academic_052, err.message ?: appString(R.string.ui_academic_051))
                }
            refreshingState.value = false
        }
    }

    private fun refreshStatusOnly() {
        if (refreshingState.value) return
        viewModelScope.launch {
            refreshingState.value = true
            runCatching { repo.refreshStudentStatus() }
                .onFailure { err ->
                    statusMessageState.value = appString(R.string.ui_academic_053, err.message ?: appString(R.string.ui_academic_051))
                }
            refreshingState.value = false
        }
    }

    fun openGroupCourses(group: AcademicGroupProgress) {
        selectedGroupState.value = group
        val programCode = repo.snapshot.value.progress?.programCode
        if (programCode.isNullOrBlank()) {
            groupCoursesState.value = ProgramCoursesLoadState.Error(appString(R.string.ui_academic_054))
            return
        }
        groupCoursesState.value = ProgramCoursesLoadState.Loading
        viewModelScope.launch {
            runCatching { repo.loadProgramCourses(programCode) }
                .onSuccess { allCourses ->
                    val filtered = allCourses.filter { course ->
                        course.groupId == group.groupId ||
                            (course.groupId == null && course.groupName == group.groupName)
                    }
                    groupCoursesState.value = ProgramCoursesLoadState.Loaded(filtered)
                }
                .onFailure { err ->
                    groupCoursesState.value = ProgramCoursesLoadState.Error(
                        message = err.message ?: appString(R.string.ui_academic_055),
                        sessionExpired = err is UpstreamException.SessionExpired,
                    )
                }
        }
    }

    fun closeGroupCourses() {
        selectedGroupState.value = null
    }

    fun clearStatusMessage() {
        statusMessageState.value = null
    }
}
