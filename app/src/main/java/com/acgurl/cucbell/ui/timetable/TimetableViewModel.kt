package com.acgurl.cucbell.ui.timetable

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.data.db.AdjustmentEntity
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.PeriodEntity
import com.acgurl.cucbell.data.db.SemesterEntity
import com.acgurl.cucbell.data.db.SyncStateEntity
import com.acgurl.cucbell.parsing.ExamItem
import com.acgurl.cucbell.parsing.UnscheduledCourse
import com.acgurl.cucbell.util.Dates
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.time.LocalDate

/**
 * 周课表 ViewModel（设计 §8.1 / M2）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TimetableViewModel(application: Application) : AndroidViewModel(application) {

    data class TimetableUiState(
        val semester: SemesterEntity? = null,
        val currentWeek: Int = 1,
        val selectedWeek: Int = 1,
        val totalWeeks: Int = 19,
        val todayDate: String = Dates.today(),
        val periods: List<PeriodEntity> = emptyList(),
        val weekEvents: List<ClassEventEntity> = emptyList(),
        val adjustments: List<AdjustmentEntity> = emptyList(),
        val unscheduledCourses: List<UnscheduledCourse> = emptyList(),
        val weekExams: List<ExamItem> = emptyList(),
    )

    private val db = AppGraph.database
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val selectedWeekOverride = MutableStateFlow<Int?>(null)

    private val semesterFlow = db.semesterDao().observeCurrent()

    init {
        viewModelScope.launch {
            AppGraph.academicRepository.ensureLoaded()
        }
    }

    val uiState: StateFlow<TimetableUiState> = combine(
        semesterFlow,
        selectedWeekOverride,
    ) { semester, overrideWeek ->
        semester to overrideWeek
    }.flatMapLatest { (semester, overrideWeek) ->
        if (semester == null) {
            flowOf(TimetableUiState())
        } else {
            val today = LocalDate.now()
            val termStartDate = semester.termStart?.let { Dates.parse(it) }
            val computedWeek = termStartDate
                ?.let { Dates.weekNumberOf(today, it) }
                ?.takeIf { it > 0 } ?: 1
            val totalWeeks = semester.totalWeeks.coerceAtLeast(1)
            val activeWeek = (overrideWeek ?: computedWeek).coerceIn(1, totalWeeks)
            val weekStartStr = termStartDate?.let { Dates.dateOf(it, activeWeek, 1) }?.let(Dates::format)
            val weekEndStr = termStartDate?.let { Dates.dateOf(it, activeWeek, 7) }?.let(Dates::format)

            combine(
                db.periodDao().observeForTerm(semester.xnxqdm),
                db.classEventDao().observeByTermAndWeek(semester.xnxqdm, activeWeek),
                db.adjustmentDao().observeForTerm(semester.xnxqdm),
                db.syncStateDao().observeAll(),
                AppGraph.academicRepository.snapshot,
            ) { periods, events, adjustments, syncStates, academicSnap ->
                val rawUnscheduled = syncStates.firstOrNull {
                    it.key == SyncStateEntity.KEY_UNSCHEDULED_COURSES_JSON
                }?.value
                val unscheduled = if (!rawUnscheduled.isNullOrBlank()) {
                    runCatching { json.decodeFromString<List<UnscheduledCourse>>(rawUnscheduled) }
                        .getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val weekExams = if (weekStartStr != null && weekEndStr != null) {
                    academicSnap.examSnapshot?.exams.orEmpty().filter { exam ->
                        val d = exam.date
                        d != null && d in weekStartStr..weekEndStr
                    }
                } else {
                    emptyList()
                }

                TimetableUiState(
                    semester = semester,
                    currentWeek = computedWeek.coerceIn(1, totalWeeks),
                    selectedWeek = activeWeek,
                    totalWeeks = totalWeeks,
                    todayDate = Dates.format(today),
                    periods = periods,
                    weekEvents = events,
                    adjustments = adjustments,
                    unscheduledCourses = unscheduled,
                    weekExams = weekExams,
                )
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TimetableUiState(),
    )

    fun previousWeek() {
        val current = uiState.value.selectedWeek
        if (current > 1) {
            selectedWeekOverride.value = current - 1
        }
    }

    fun nextWeek() {
        val s = uiState.value
        if (s.selectedWeek < s.totalWeeks) {
            selectedWeekOverride.value = s.selectedWeek + 1
        }
    }

    fun backToCurrentWeek() {
        selectedWeekOverride.value = null
    }

    fun selectWeek(week: Int) {
        val total = uiState.value.totalWeeks.coerceAtLeast(1)
        selectedWeekOverride.value = week.coerceIn(1, total)
    }
}
