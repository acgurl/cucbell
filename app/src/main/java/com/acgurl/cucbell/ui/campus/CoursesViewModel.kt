package com.acgurl.cucbell.ui.campus

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.LmsCourse
import com.acgurl.cucbell.parsing.LmsCourseDetail
import com.acgurl.cucbell.ui.todos.openExternalUrl
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

enum class CourseTab {
    SCORES,
    BULLETINS,
    MODULES,
}

sealed interface CourseDetailLoadState {
    data object Loading : CourseDetailLoadState
    data class Loaded(val detail: LmsCourseDetail) : CourseDetailLoadState
    data class Error(val message: String, val sessionExpired: Boolean = false) : CourseDetailLoadState
}

/**
 * 畅课课程页 ViewModel：我的课程列表 + 单课成绩构成 / 公告 / 章节（按需加载）。
 */
class CoursesViewModel(application: Application) : AndroidViewModel(application) {

    data class CoursesUiState(
        val courses: List<LmsCourse> = emptyList(),
        val semesters: Map<Long, String> = emptyMap(),
        val selectedSemesterId: Long? = null,
        val availableSemesters: List<Pair<Long, String>> = emptyList(),
        val updatedAt: Long? = null,
        val refreshing: Boolean = false,
        val casNeedsRenew: Boolean = false,
        val statusMessage: String? = null,
        val selectedCourse: LmsCourse? = null,
        val detailLoadState: CourseDetailLoadState = CourseDetailLoadState.Loading,
        val activeTab: CourseTab = CourseTab.SCORES,
    )

    private val repo = AppGraph.lmsCourseRepository

    private val selectedSemesterIdState = MutableStateFlow<Long?>(null)
    private val refreshingState = MutableStateFlow(false)
    private val statusMessageState = MutableStateFlow<String?>(null)
    private val selectedCourseState = MutableStateFlow<LmsCourse?>(null)
    private val detailLoadState = MutableStateFlow<CourseDetailLoadState>(CourseDetailLoadState.Loading)
    private val activeTabState = MutableStateFlow(CourseTab.SCORES)
    private var detailJob: Job? = null

    private data class LocalState(
        val semesterId: Long?,
        val refreshing: Boolean,
        val statusMessage: String?,
        val selectedCourse: LmsCourse?,
        val detailState: CourseDetailLoadState,
        val tab: CourseTab,
    )

    private val localFlow = combine(
        combine(selectedSemesterIdState, refreshingState, statusMessageState) { id, refreshing, msg ->
            Triple(id, refreshing, msg)
        },
        combine(selectedCourseState, detailLoadState, activeTabState) { course, detail, tab ->
            Triple(course, detail, tab)
        },
    ) { (semesterId, refreshing, msg), (course, detail, tab) ->
        LocalState(semesterId, refreshing, msg, course, detail, tab)
    }

    val uiState: StateFlow<CoursesUiState> = combine(
        repo.snapshot,
        localFlow,
    ) { snap, local ->
        val semesters = LinkedHashMap<Long, String>()
        snap.courses.forEach { course ->
            val id = course.semesterId
            val name = course.semesterName
            if (id != null && !name.isNullOrBlank() && !semesters.containsKey(id)) {
                semesters[id] = name
            }
        }
        val available = semesters.entries.map { it.key to it.value }
        val filtered = local.semesterId?.let { id -> snap.courses.filter { it.semesterId == id } }
            ?: snap.courses
        CoursesUiState(
            courses = filtered,
            semesters = semesters,
            selectedSemesterId = local.semesterId,
            availableSemesters = available,
            updatedAt = snap.updatedAt,
            refreshing = local.refreshing,
            casNeedsRenew = snap.casNeedsRenew,
            statusMessage = local.statusMessage,
            selectedCourse = local.selectedCourse,
            detailLoadState = local.detailState,
            activeTab = local.tab,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CoursesUiState(),
    )

    init {
        viewModelScope.launch {
            repo.ensureLoaded()
            if (repo.snapshot.value.courses.isEmpty()) {
                refresh()
            }
        }
    }

    fun selectSemester(id: Long?) {
        selectedSemesterIdState.value = id
    }

    fun selectTab(tab: CourseTab) {
        activeTabState.value = tab
    }

    fun refresh() {
        if (refreshingState.value) return
        viewModelScope.launch {
            refreshingState.value = true
            statusMessageState.value = null
            runCatching { repo.refreshCourses() }
                .onFailure { err ->
                    statusMessageState.value = appString(R.string.ui_courses_029, err.message ?: appString(R.string.ui_academic_047))
                }
            refreshingState.value = false
        }
    }

    fun openCourse(course: LmsCourse) {
        selectedCourseState.value = course
        val cached = repo.cachedDetail(course.id)
        if (cached != null) {
            detailJob?.cancel()
            detailLoadState.value = CourseDetailLoadState.Loaded(cached)
            return
        }
        fetchDetail(course, forceRefresh = false)
    }

    fun refreshSelectedDetail() {
        val course = selectedCourseState.value ?: return
        fetchDetail(course, forceRefresh = true)
    }

    fun closeCourseDetail() {
        detailJob?.cancel()
        detailJob = null
        selectedCourseState.value = null
    }

    fun openCourseInBrowser(course: LmsCourse, context: Context) {
        val url = course.url?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (!openExternalUrl(context, url)) {
            statusMessageState.value = appString(R.string.ui_courses_030)
        }
    }

    fun clearStatusMessage() {
        statusMessageState.value = null
    }

    private fun fetchDetail(course: LmsCourse, forceRefresh: Boolean) {
        detailJob?.cancel()
        detailLoadState.value = CourseDetailLoadState.Loading
        detailJob = viewModelScope.launch {
            runCatching { repo.loadCourseDetail(course.id, forceRefresh) }
                .onSuccess { detail ->
                    if (selectedCourseState.value?.id == course.id) {
                        detailLoadState.value = CourseDetailLoadState.Loaded(detail)
                    }
                }
                .onFailure { err ->
                    if (selectedCourseState.value?.id == course.id) {
                        detailLoadState.value = CourseDetailLoadState.Error(
                            message = err.message ?: appString(R.string.ui_courses_031),
                            sessionExpired = err is UpstreamException.SessionExpired,
                        )
                    }
                }
        }
    }
}
