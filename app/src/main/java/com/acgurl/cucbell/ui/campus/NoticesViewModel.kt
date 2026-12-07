package com.acgurl.cucbell.ui.campus

import com.acgurl.cucbell.sync.*

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.NoticeAttachment
import com.acgurl.cucbell.parsing.NoticeColumn
import com.acgurl.cucbell.parsing.NoticeItem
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

/**
 * 校园公告全页 ViewModel：栏目切换、关键词/未读筛选、分页加载与详情 Sheet。
 */
class NoticesViewModel(application: Application) : AndroidViewModel(application) {

    data class NoticesUiState(
        val columns: List<NoticeColumn> = emptyList(),
        val selectedColumnId: String? = null,
        val searchQuery: String = "",
        val unreadOnly: Boolean = false,
        val items: List<NoticeItem> = emptyList(),
        val filteredItems: List<NoticeItem> = emptyList(),
        val page: Int = 1,
        val totalPages: Int = 0,
        val total: Int = 0,
        val loading: Boolean = false,
        val loadingMore: Boolean = false,
        val errorMessage: String? = null,
        val casNeedsRenew: Boolean = false,
        val selectedNotice: NoticeItem? = null,
        val detailLoadState: NoticeDetailLoadState = NoticeDetailLoadState.Loading,
    )

    private val repo = AppGraph.campusRepository

    private val filterState = MutableStateFlow(FilterSnapshot())
    private val pageState = MutableStateFlow(PageSnapshot())
    private val loadingState = MutableStateFlow(LoadingFlags())
    private val errorState = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val selectedNoticeState = MutableStateFlow<NoticeItem?>(null)
    private val detailLoadState = MutableStateFlow<NoticeDetailLoadState>(NoticeDetailLoadState.Loading)

    private var listJob: Job? = null
    private var detailJob: Job? = null

    private data class FilterSnapshot(
        val columnId: String? = null,
        val query: String = "",
        val unreadOnly: Boolean = false,
    )

    private data class PageSnapshot(
        val items: List<NoticeItem> = emptyList(),
        val page: Int = 1,
        val totalPages: Int = 0,
        val total: Int = 0,
    )

    private data class LoadingFlags(
        val loading: Boolean = false,
        val loadingMore: Boolean = false,
    )

    private val metaFlow = combine(
        repo.snapshot,
        filterState,
        pageState,
        loadingState,
        errorState,
    ) { snap, filter, pageSnap, flags, err ->
        val baseItems = if (pageSnap.items.isEmpty() && filter.columnId == null && snap.latestNotices.isNotEmpty()) {
            snap.latestNotices
        } else {
            pageSnap.items
        }
        val filtered = applyLocalFilter(baseItems, filter.query, filter.unreadOnly)
        MetaSnapshot(
            columns = snap.noticeColumns,
            filter = filter,
            items = baseItems,
            filteredItems = filtered,
            page = pageSnap.page,
            totalPages = pageSnap.totalPages,
            total = if (pageSnap.total > 0) pageSnap.total else snap.noticesTotal,
            loading = flags.loading,
            loadingMore = flags.loadingMore,
            errorMessage = err.first,
            casNeedsRenew = err.second || snap.casNeedsRenew,
        )
    }

    private data class MetaSnapshot(
        val columns: List<NoticeColumn>,
        val filter: FilterSnapshot,
        val items: List<NoticeItem>,
        val filteredItems: List<NoticeItem>,
        val page: Int,
        val totalPages: Int,
        val total: Int,
        val loading: Boolean,
        val loadingMore: Boolean,
        val errorMessage: String?,
        val casNeedsRenew: Boolean,
    )

    val uiState: StateFlow<NoticesUiState> = combine(
        metaFlow,
        selectedNoticeState,
        detailLoadState,
    ) { meta, selectedNotice, detailState ->
        NoticesUiState(
            columns = meta.columns,
            selectedColumnId = meta.filter.columnId,
            searchQuery = meta.filter.query,
            unreadOnly = meta.filter.unreadOnly,
            items = meta.items,
            filteredItems = meta.filteredItems,
            page = meta.page,
            totalPages = meta.totalPages,
            total = meta.total,
            loading = meta.loading,
            loadingMore = meta.loadingMore,
            errorMessage = meta.errorMessage,
            casNeedsRenew = meta.casNeedsRenew,
            selectedNotice = selectedNotice,
            detailLoadState = detailState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = NoticesUiState(),
    )

    init {
        viewModelScope.launch {
            repo.ensureLoaded()
            if (repo.snapshot.value.noticeColumns.isEmpty()) {
                runCatching { repo.loadNoticeColumns() }
            }
            loadPage(page = 1, append = false)
        }
    }

    fun refresh() {
        viewModelScope.launch {
            runCatching { repo.loadNoticeColumns() }
            loadPage(page = 1, append = false)
        }
    }

    fun selectColumn(columnId: String?) {
        if (filterState.value.columnId == columnId) return
        filterState.value = filterState.value.copy(columnId = columnId)
        loadPage(page = 1, append = false)
    }

    fun updateSearchQuery(query: String) {
        filterState.value = filterState.value.copy(query = query)
    }

    fun toggleUnreadOnly() {
        filterState.value = filterState.value.copy(unreadOnly = !filterState.value.unreadOnly)
    }

    fun loadMore() {
        val current = pageState.value
        val flags = loadingState.value
        if (flags.loading || flags.loadingMore || current.page >= current.totalPages) return
        loadPage(page = current.page + 1, append = true)
    }

    fun openNotice(item: NoticeItem) {
        selectedNoticeState.value = item
        val id = item.id
        if (id.isNullOrBlank()) {
            detailLoadState.value = NoticeDetailLoadState.Error(appString(R.string.ui_campus_050))
            return
        }
        val cached = repo.cachedNoticeDetail(id)
        if (cached != null) {
            detailJob?.cancel()
            detailLoadState.value = NoticeDetailLoadState.Loaded(cached)
            return
        }
        fetchNoticeDetail(id, forceRefresh = false)
    }

    fun refreshSelectedNotice() {
        val id = selectedNoticeState.value?.id ?: return
        fetchNoticeDetail(id, forceRefresh = true)
    }

    fun closeNoticeDetail() {
        detailJob?.cancel()
        detailJob = null
        selectedNoticeState.value = null
    }

    fun openAttachment(attachment: NoticeAttachment, context: Context) {
        val resolved = repo.resolvePortalUrl(attachment.url)
        if (resolved == null || !openExternalUrl(context, resolved)) {
            errorState.value = appString(R.string.ui_campus_051) to false
        }
    }

    fun openNoticeInBrowser(item: NoticeItem, context: Context) {
        val url = repo.noticeWebUrl(item)
        if (!openExternalUrl(context, url)) {
            errorState.value = appString(R.string.ui_campus_052) to false
        }
    }

    fun clearError() {
        errorState.value = null to false
    }

    private fun loadPage(page: Int, append: Boolean) {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            if (append) {
                loadingState.value = loadingState.value.copy(loadingMore = true)
            } else {
                loadingState.value = loadingState.value.copy(loading = true)
                errorState.value = null to false
            }

            val columnId = filterState.value.columnId
            runCatching {
                repo.loadNoticePage(columnId = columnId, page = page, pageSize = 20)
            }.onSuccess { result ->
                val merged = if (append) {
                    (pageState.value.items + result.items).distinctBy { it.id ?: it.hashCode().toString() }
                } else {
                    result.items
                }
                pageState.value = PageSnapshot(
                    items = merged,
                    page = result.page,
                    totalPages = result.totalPages,
                    total = result.total,
                )
            }.onFailure { err ->
                errorState.value = (err.message ?: appString(R.string.ui_notices_009)) to (err is UpstreamException.SessionExpired)
            }

            loadingState.value = loadingState.value.copy(loading = false, loadingMore = false)
        }
    }

    private fun fetchNoticeDetail(noticeId: String, forceRefresh: Boolean) {
        detailJob?.cancel()
        detailLoadState.value = NoticeDetailLoadState.Loading
        detailJob = viewModelScope.launch {
            runCatching { repo.loadNoticeDetail(noticeId, forceRefresh = forceRefresh) }
                .onSuccess { detail ->
                    if (selectedNoticeState.value?.id == noticeId) {
                        detailLoadState.value = NoticeDetailLoadState.Loaded(detail)
                    }
                }
                .onFailure { err ->
                    if (selectedNoticeState.value?.id == noticeId) {
                        detailLoadState.value = NoticeDetailLoadState.Error(
                            message = err.message ?: appString(R.string.ui_campus_053),
                            sessionExpired = err is UpstreamException.SessionExpired,
                        )
                    }
                }
        }
    }

    private fun applyLocalFilter(
        items: List<NoticeItem>,
        query: String,
        unreadOnly: Boolean,
    ): List<NoticeItem> {
        val key = query.trim().lowercase()
        return items.filter { item ->
            if (unreadOnly && item.read) return@filter false
            if (key.isEmpty()) return@filter true
            listOf(item.title, item.summary, item.department, item.columnName, item.publisher)
                .any { field -> field?.lowercase()?.contains(key) == true }
        }
    }
}
