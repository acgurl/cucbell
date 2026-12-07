package com.acgurl.cucbell.ui.campus

import com.acgurl.cucbell.sync.*

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.ClassroomBuilding
import com.acgurl.cucbell.parsing.ClassroomCalendar
import com.acgurl.cucbell.parsing.ClassroomItem
import com.acgurl.cucbell.parsing.ClassroomSlotStatus
import com.acgurl.cucbell.util.Dates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

/**
 * 空闲教室查询 ViewModel（workflow.cuc.edu.cn/reservation）。
 */
class ClassroomsViewModel(application: Application) : AndroidViewModel(application) {

    data class ClassroomsUiState(
        val buildings: List<ClassroomBuilding> = emptyList(),
        val selectedBuildingId: String? = null,
        val selectedDate: String = Dates.today(),
        val dateOptions: List<Pair<String, String>> = emptyList(),
        val selectedTimeSlotId: String? = null,
        val freeOnly: Boolean = true,
        val calendar: ClassroomCalendar? = null,
        val filteredRooms: List<ClassroomItem> = emptyList(),
        val isPastBookingCutoff: Boolean = false,
        val loading: Boolean = false,
        val casNeedsRenew: Boolean = false,
        val statusMessage: String? = null,
    )

    private val selectedBuildingIdState = MutableStateFlow<String?>(null)
    private val selectedDateState = MutableStateFlow(Dates.today())
    private val selectedTimeSlotIdState = MutableStateFlow<String?>(null)
    private val freeOnlyState = MutableStateFlow(true)
    private val calendarState = MutableStateFlow<ClassroomCalendar?>(null)
    private val loadingState = MutableStateFlow(false)
    private val statusMessageState = MutableStateFlow<String?>(null)

    private val repo = AppGraph.campusRepository
    private var loadJob: Job? = null

    private val dateOptions = buildDateOptions(LocalDate.now())

    private data class FilterSlice(
        val buildingId: String?,
        val date: String,
        val timeSlotId: String?,
        val freeOnly: Boolean,
        val loading: Boolean,
    )

    private val filterFlow = combine(
        selectedBuildingIdState,
        selectedDateState,
        selectedTimeSlotIdState,
        freeOnlyState,
        loadingState,
    ) { b, d, t, freeOnly, loading ->
        FilterSlice(b, d, t, freeOnly, loading)
    }

    val uiState: StateFlow<ClassroomsUiState> = combine(
        repo.snapshot,
        filterFlow,
        calendarState,
        statusMessageState,
    ) { snap, filter, calendar, msg ->
        val buildings = snap.classroomBuildings
        val activeBuildingId = filter.buildingId?.takeIf { id -> buildings.any { it.id == id } }
            ?: buildings.firstOrNull()?.id

        val rooms = calendar?.rooms.orEmpty()
        val selectedSlot = filter.timeSlotId?.takeIf { sid ->
            calendar?.timeSlots?.any { it.id == sid } == true
        }
        val filteredRooms = rooms.filter { room ->
            if (!filter.freeOnly) return@filter true
            if (selectedSlot != null) {
                room.statusFor(selectedSlot) == ClassroomSlotStatus.FREE
            } else {
                room.freeSlotCount() > 0
            }
        }

        ClassroomsUiState(
            buildings = buildings,
            selectedBuildingId = activeBuildingId,
            selectedDate = filter.date,
            dateOptions = dateOptions,
            selectedTimeSlotId = selectedSlot,
            freeOnly = filter.freeOnly,
            calendar = calendar,
            filteredRooms = filteredRooms,
            isPastBookingCutoff = calendar?.isPastBookingCutoff() == true,
            loading = filter.loading,
            casNeedsRenew = snap.casNeedsRenew,
            statusMessage = msg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ClassroomsUiState(dateOptions = dateOptions),
    )

    init {
        loadJob = viewModelScope.launch {
            repo.ensureLoaded()
            loadInitial()
        }
    }

    private suspend fun loadInitial() {
        loadingState.value = true
        statusMessageState.value = null
        try {
            val buildings = runCatching { repo.loadClassroomBuildings(forceRefresh = false) }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    handleErr(err, appString(R.string.ui_classrooms_018))
                }
                .getOrNull()
            val firstId = selectedBuildingIdState.value ?: buildings?.firstOrNull()?.id
            if (firstId != null) {
                selectedBuildingIdState.value = firstId
                val initialCal = fetchCalendarInternal(firstId, selectedDateState.value)
                if (initialCal != null && initialCal.isPastBookingCutoff()) {
                    for ((candidateDate, candidateLabel) in dateOptions.drop(1).take(4)) {
                        val nextCal = runCatching { repo.loadClassroomCalendar(firstId, candidateDate) }
                            .onFailure { err -> if (err is CancellationException) throw err }
                            .getOrNull()
                        if (nextCal != null && !nextCal.isPastBookingCutoff()) {
                            selectedDateState.value = candidateDate
                            calendarState.value = nextCal
                            statusMessageState.value =
                                appString(R.string.ui_classrooms_019, candidateLabel)
                            break
                        }
                    }
                }
            }
        } finally {
            loadingState.value = false
        }
    }

    fun refresh() {
        if (loadingState.value) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            loadingState.value = true
            statusMessageState.value = null
            try {
                val buildings = runCatching { repo.loadClassroomBuildings(forceRefresh = true) }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        handleErr(err, appString(R.string.ui_classrooms_020))
                    }
                    .getOrNull()
                val targetId = selectedBuildingIdState.value
                    ?.takeIf { id -> buildings?.any { it.id == id } == true }
                    ?: buildings?.firstOrNull()?.id
                if (targetId != null) {
                    selectedBuildingIdState.value = targetId
                    fetchCalendarInternal(targetId, selectedDateState.value)
                }
            } finally {
                loadingState.value = false
            }
        }
    }

    fun selectBuilding(buildingId: String) {
        if (buildingId == selectedBuildingIdState.value && calendarState.value?.buildingId == buildingId) return
        loadJob?.cancel()
        selectedBuildingIdState.value = buildingId
        selectedTimeSlotIdState.value = null
        statusMessageState.value = null
        loadCalendar(buildingId, selectedDateState.value)
    }

    fun selectDate(date: String) {
        if (date == selectedDateState.value) return
        loadJob?.cancel()
        selectedDateState.value = date
        selectedTimeSlotIdState.value = null
        statusMessageState.value = null
        val buildingId = uiState.value.selectedBuildingId ?: return
        loadCalendar(buildingId, date)
    }

    fun selectTimeSlot(slotId: String?) {
        selectedTimeSlotIdState.value = if (selectedTimeSlotIdState.value == slotId) null else slotId
    }

    fun toggleFreeOnly() {
        freeOnlyState.value = !freeOnlyState.value
    }

    private fun loadCalendar(buildingId: String, date: String) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            loadingState.value = true
            statusMessageState.value = null
            try {
                fetchCalendarInternal(buildingId, date)
            } finally {
                loadingState.value = false
            }
        }
    }

    private suspend fun fetchCalendarInternal(buildingId: String, date: String): ClassroomCalendar? {
        return runCatching { repo.loadClassroomCalendar(buildingId, date) }
            .onSuccess { cal ->
                if (buildingId == selectedBuildingIdState.value && date == selectedDateState.value) {
                    calendarState.value = cal
                }
            }
            .onFailure { err ->
                if (err is CancellationException) throw err
                handleErr(err, appString(R.string.ui_classrooms_021))
            }
            .getOrNull()
    }

    private fun handleErr(err: Throwable, prefix: String) {
        statusMessageState.value = when (err) {
            is UpstreamException.SessionExpired -> appString(R.string.ui_classrooms_022)
            else -> "${prefix}：${err.message ?: appString(R.string.ui_academic_051)}"
        }
    }

    fun clearStatusMessage() {
        statusMessageState.value = null
    }

    private fun buildDateOptions(today: LocalDate): List<Pair<String, String>> =
        (0L..6L).map { offset ->
            val date = today.plusDays(offset)
            val label = when (offset) {
                0L -> appString(R.string.ui_classrooms_023)
                1L -> appString(R.string.ui_classrooms_024)
                2L -> appString(R.string.ui_classrooms_025)
                else -> "${date.monthValue}/${date.dayOfMonth} ${weekdayShortLabel(date.dayOfWeek)}"
            }
            Dates.format(date) to label
        }

    private fun weekdayShortLabel(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
        DayOfWeek.MONDAY -> appString(R.string.ui_classrooms_026)
        DayOfWeek.TUESDAY -> appString(R.string.ui_classrooms_027)
        DayOfWeek.WEDNESDAY -> appString(R.string.ui_classrooms_028)
        DayOfWeek.THURSDAY -> appString(R.string.ui_classrooms_029)
        DayOfWeek.FRIDAY -> appString(R.string.ui_classrooms_030)
        DayOfWeek.SATURDAY -> appString(R.string.ui_classrooms_031)
        DayOfWeek.SUNDAY -> appString(R.string.ui_classrooms_032)
    }
}
