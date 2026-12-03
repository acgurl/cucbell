package com.acgurl.cucbell.ui.campus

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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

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

    private val dateOptions = run {
        val today = LocalDate.now()
        listOf(
            Dates.format(today) to "今天",
            Dates.format(today.plusDays(1)) to "明天",
            Dates.format(today.plusDays(2)) to "后天",
        )
    }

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
        viewModelScope.launch {
            repo.ensureLoaded()
            loadInitial()
        }
    }

    private suspend fun loadInitial() {
        loadingState.value = true
        statusMessageState.value = null
        val buildings = runCatching { repo.loadClassroomBuildings(forceRefresh = false) }
            .onFailure { err -> handleErr(err, "加载教学楼失败") }
            .getOrNull()
        val firstId = selectedBuildingIdState.value ?: buildings?.firstOrNull()?.id
        if (firstId != null) {
            selectedBuildingIdState.value = firstId
            fetchCalendarInternal(firstId, selectedDateState.value)
        }
        loadingState.value = false
    }

    fun refresh() {
        if (loadingState.value) return
        viewModelScope.launch {
            loadingState.value = true
            statusMessageState.value = null
            val buildings = runCatching { repo.loadClassroomBuildings(forceRefresh = true) }
                .onFailure { err -> handleErr(err, "刷新教学楼失败") }
                .getOrNull()
            val targetId = selectedBuildingIdState.value
                ?.takeIf { id -> buildings?.any { it.id == id } == true }
                ?: buildings?.firstOrNull()?.id
            if (targetId != null) {
                selectedBuildingIdState.value = targetId
                fetchCalendarInternal(targetId, selectedDateState.value)
            }
            loadingState.value = false
        }
    }

    fun selectBuilding(buildingId: String) {
        if (buildingId == selectedBuildingIdState.value && calendarState.value?.buildingId == buildingId) return
        selectedBuildingIdState.value = buildingId
        selectedTimeSlotIdState.value = null
        loadCalendar(buildingId, selectedDateState.value)
    }

    fun selectDate(date: String) {
        if (date == selectedDateState.value) return
        selectedDateState.value = date
        selectedTimeSlotIdState.value = null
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
        viewModelScope.launch {
            loadingState.value = true
            statusMessageState.value = null
            fetchCalendarInternal(buildingId, date)
            loadingState.value = false
        }
    }

    private suspend fun fetchCalendarInternal(buildingId: String, date: String) {
        runCatching { repo.loadClassroomCalendar(buildingId, date) }
            .onSuccess { calendarState.value = it }
            .onFailure { err -> handleErr(err, "查询教室状态失败") }
    }

    private fun handleErr(err: Throwable, prefix: String) {
        statusMessageState.value = when (err) {
            is UpstreamException.SessionExpired -> "空闲教室会话已过期，请点击上方横幅续期"
            else -> "$prefix：${err.message ?: "未知错误"}"
        }
    }

    fun clearStatusMessage() {
        statusMessageState.value = null
    }
}
