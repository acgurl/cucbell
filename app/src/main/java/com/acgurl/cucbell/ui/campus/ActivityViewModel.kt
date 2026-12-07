package com.acgurl.cucbell.ui.campus

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.R
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.ActivityCategory
import com.acgurl.cucbell.parsing.ActivityDetail
import com.acgurl.cucbell.parsing.ActivityFavorite
import com.acgurl.cucbell.parsing.ActivityHome
import com.acgurl.cucbell.parsing.ActivityRegistration
import com.acgurl.cucbell.parsing.ActivityRegistrationFilter
import com.acgurl.cucbell.parsing.ActivitySummary
import com.acgurl.cucbell.parsing.ActivityTicket
import com.acgurl.cucbell.ui.appString
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ActivitySection {
    DISCOVER,
    MINE,
}

enum class ActivityMineSection {
    REGISTRATIONS,
    FAVORITES,
    TICKETS,
}

sealed interface ActivityDetailLoadState {
    data object Loading : ActivityDetailLoadState
    data class Loaded(val detail: ActivityDetail) : ActivityDetailLoadState
    data class Error(val message: String, val sessionExpired: Boolean = false) : ActivityDetailLoadState
}

/**
 * 校园活动页 ViewModel：发现（搜索/分类/分页）与我的（报名/想看/票券）双区，
 * 详情使用底部面板；只读取上游数据，报名跳官方网页。
 */
class ActivityViewModel(application: Application) : AndroidViewModel(application) {

    data class ActivityUiState(
        val section: ActivitySection = ActivitySection.DISCOVER,
        val mineSection: ActivityMineSection = ActivityMineSection.REGISTRATIONS,
        val registrationFilter: ActivityRegistrationFilter = ActivityRegistrationFilter.ALL,
        val home: ActivityHome? = null,
        val categories: List<ActivityCategory> = emptyList(),
        val activities: List<ActivitySummary> = emptyList(),
        val page: Int = 1,
        val totalPages: Int = 0,
        val total: Int = 0,
        val query: String = "",
        val selectedCategoryId: Long? = null,
        val loading: Boolean = false,
        val loadingMore: Boolean = false,
        val mineLoading: Boolean = false,
        val registrations: List<ActivityRegistration> = emptyList(),
        val favorites: List<ActivityFavorite> = emptyList(),
        val tickets: List<ActivityTicket> = emptyList(),
        val mineUpdatedAt: Long? = null,
        val errorMessage: String? = null,
        val casNeedsRenew: Boolean = false,
        val selectedActivity: ActivitySummary? = null,
        val detailLoadState: ActivityDetailLoadState = ActivityDetailLoadState.Loading,
    ) {
        val hasFilters: Boolean
            get() = query.isNotBlank() || selectedCategoryId != null

        val filteredRegistrations: List<ActivityRegistration>
            get() = registrations.filter { registrationFilter.matches(it.status) }
    }

    private val repo = AppGraph.activityRepository
    private val _uiState = MutableStateFlow(ActivityUiState())
    val uiState: StateFlow<ActivityUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var listJob: Job? = null
    private var mineJob: Job? = null
    private var detailJob: Job? = null

    init {
        viewModelScope.launch {
            repo.snapshot.collect { snap ->
                _uiState.update { current ->
                    current.copy(
                        home = snap.home,
                        categories = snap.categories,
                        registrations = snap.registrations,
                        favorites = snap.favorites,
                        tickets = snap.tickets,
                        mineUpdatedAt = snap.mineUpdatedAt,
                        casNeedsRenew = snap.casNeedsRenew,
                    )
                }
            }
        }
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, errorMessage = null) }
            runCatching { repo.refreshHomeIfStale() }
                .onFailure { handleError(it, showMessage = false) }
            runCatching { loadPageInternal(page = 1, append = false) }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(loading = false) }
        }
    }

    fun refresh() {
        if (_uiState.value.loading) return
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, errorMessage = null) }
            runCatching { repo.refreshHome(force = true) }
                .onFailure { handleError(it, showMessage = false) }
            if (_uiState.value.section == ActivitySection.DISCOVER) {
                runCatching { loadPageInternal(page = 1, append = false) }
                    .onFailure { handleError(it) }
            } else {
                runCatching { refreshMineInternal() }
                    .onFailure { handleError(it) }
            }
            _uiState.update { it.copy(loading = false) }
        }
    }

    fun selectSection(section: ActivitySection) {
        if (_uiState.value.section == section) return
        _uiState.update { it.copy(section = section, errorMessage = null) }
        if (section == ActivitySection.MINE) {
            val updatedAt = _uiState.value.mineUpdatedAt ?: 0L
            if (System.currentTimeMillis() - updatedAt >= MINE_STALE_MILLIS) {
                refreshMine()
            }
        }
    }

    fun selectMineSection(section: ActivityMineSection) {
        _uiState.update { it.copy(mineSection = section) }
    }

    fun selectRegistrationFilter(filter: ActivityRegistrationFilter) {
        _uiState.update { it.copy(registrationFilter = filter) }
    }

    fun updateQuery(value: String) {
        _uiState.update { it.copy(query = value) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(350)
            loadFirstPage()
        }
    }

    fun clearQuery() {
        searchJob?.cancel()
        if (_uiState.value.query.isEmpty()) return
        _uiState.update { it.copy(query = "") }
        loadFirstPage()
    }

    fun selectCategory(categoryId: Long?) {
        if (_uiState.value.selectedCategoryId == categoryId) return
        _uiState.update { it.copy(selectedCategoryId = categoryId) }
        loadFirstPage()
    }

    fun loadMore() {
        val state = _uiState.value
        if (state.loading || state.loadingMore || state.page >= state.totalPages) return
        viewModelScope.launch {
            runCatching { loadPageInternal(page = state.page + 1, append = true) }
                .onFailure { handleError(it) }
        }
    }

    fun refreshMine() {
        if (_uiState.value.mineLoading) return
        viewModelScope.launch {
            runCatching { refreshMineInternal() }
                .onFailure { handleError(it) }
        }
    }

    fun openDetail(item: ActivitySummary) {
        val id = item.id ?: return
        detailJob?.cancel()
        _uiState.update {
            it.copy(
                selectedActivity = item,
                detailLoadState = ActivityDetailLoadState.Loading,
            )
        }
        val cached = repo.cachedDetail(id)
        if (cached != null) {
            _uiState.update { it.copy(detailLoadState = ActivityDetailLoadState.Loaded(cached)) }
            return
        }
        fetchDetail(id, forceRefresh = false)
    }

    fun refreshDetail() {
        val id = _uiState.value.selectedActivity?.id ?: return
        fetchDetail(id, forceRefresh = true)
    }

    fun closeDetail() {
        detailJob?.cancel()
        detailJob = null
        _uiState.update { it.copy(selectedActivity = null) }
    }

    fun webUrl(id: Long?): String? = repo.activityWebUrl(id)

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private fun loadFirstPage() {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            _uiState.update { it.copy(loading = true, errorMessage = null) }
            runCatching { loadPageInternal(page = 1, append = false) }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(loading = false) }
        }
    }

    private suspend fun loadPageInternal(page: Int, append: Boolean) {
        if (append) {
            _uiState.update { it.copy(loadingMore = true) }
        }
        try {
            val state = _uiState.value
            val result = repo.loadActivities(
                page = page,
                pageSize = PAGE_SIZE,
                search = state.query,
                categoryId = state.selectedCategoryId,
            )
            _uiState.update { current ->
                current.copy(
                    activities = if (append) current.activities + result.items else result.items,
                    page = result.page,
                    totalPages = result.totalPages,
                    total = result.total,
                )
            }
        } finally {
            if (append) _uiState.update { it.copy(loadingMore = false) }
        }
    }

    private suspend fun refreshMineInternal() {
        _uiState.update { it.copy(mineLoading = true, errorMessage = null) }
        try {
            val result = repo.refreshMine()
            result.error?.let { handleError(it) }
        } finally {
            _uiState.update { it.copy(mineLoading = false) }
        }
    }

    private fun fetchDetail(id: Long, forceRefresh: Boolean) {
        detailJob = viewModelScope.launch {
            _uiState.update { it.copy(detailLoadState = ActivityDetailLoadState.Loading) }
            runCatching { repo.loadDetail(id, forceRefresh = forceRefresh) }
                .onSuccess { detail ->
                    _uiState.update {
                        if (it.selectedActivity?.id == id) {
                            it.copy(detailLoadState = ActivityDetailLoadState.Loaded(detail))
                        } else {
                            it
                        }
                    }
                }
                .onFailure { err ->
                    val sessionExpired = err is UpstreamException.SessionExpired
                    if (sessionExpired) {
                        _uiState.update { it.copy(casNeedsRenew = true) }
                    }
                    _uiState.update {
                        if (it.selectedActivity?.id == id) {
                            it.copy(
                                detailLoadState = ActivityDetailLoadState.Error(
                                    message = err.message ?: appString(R.string.ui_academic_051),
                                    sessionExpired = sessionExpired,
                                ),
                            )
                        } else {
                            it
                        }
                    }
                }
        }
    }

    private fun handleError(error: Throwable, showMessage: Boolean = true) {
        val sessionExpired = error is UpstreamException.SessionExpired
        _uiState.update {
            it.copy(
                casNeedsRenew = it.casNeedsRenew || sessionExpired,
                errorMessage = if (!showMessage || sessionExpired) {
                    it.errorMessage
                } else {
                    appString(
                        R.string.activity_error_prefix,
                        error.message ?: appString(R.string.ui_academic_051),
                    )
                },
            )
        }
    }

    private companion object {
        const val PAGE_SIZE = 20
        const val MINE_STALE_MILLIS = 15L * 60_000L
    }
}