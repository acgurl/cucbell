package com.acgurl.cucbell.ui.campus

import com.acgurl.cucbell.sync.*

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.MessageApp
import com.acgurl.cucbell.parsing.MessageDetail
import com.acgurl.cucbell.parsing.MessageItem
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

sealed interface MessageDetailLoadState {
    data object Loading : MessageDetailLoadState
    data class Loaded(val detail: MessageDetail) : MessageDetailLoadState
    data class Error(val message: String, val sessionExpired: Boolean = false) : MessageDetailLoadState
}

/**
 * 消息中心页 ViewModel：应用筛选、仅未读、分页加载与详情 Sheet（全部只读，不改已读状态）。
 */
class MessagesViewModel(application: Application) : AndroidViewModel(application) {

    data class MessagesUiState(
        val apps: List<MessageApp> = emptyList(),
        val selectedAppId: String? = null,
        val unreadOnly: Boolean = false,
        val items: List<MessageItem> = emptyList(),
        val page: Int = 1,
        val totalPages: Int = 0,
        val total: Int = 0,
        val unreadCount: Int = 0,
        val loading: Boolean = false,
        val loadingMore: Boolean = false,
        val errorMessage: String? = null,
        val casNeedsRenew: Boolean = false,
        val selectedMessage: MessageItem? = null,
        val detailLoadState: MessageDetailLoadState = MessageDetailLoadState.Loading,
    )

    private val repo = AppGraph.campusRepository

    private data class FilterSnapshot(
        val appId: String? = null,
        val unreadOnly: Boolean = false,
    )

    private data class PageSnapshot(
        val items: List<MessageItem> = emptyList(),
        val page: Int = 1,
        val totalPages: Int = 0,
        val total: Int = 0,
        val unreadCount: Int = 0,
    )

    private data class LoadingFlags(
        val loading: Boolean = false,
        val loadingMore: Boolean = false,
    )

    private val appsState = MutableStateFlow<List<MessageApp>>(emptyList())
    private val filterState = MutableStateFlow(FilterSnapshot())
    private val pageState = MutableStateFlow(PageSnapshot())
    private val loadingState = MutableStateFlow(LoadingFlags())
    private val errorState = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val selectedMessageState = MutableStateFlow<MessageItem?>(null)
    private val detailLoadState = MutableStateFlow<MessageDetailLoadState>(MessageDetailLoadState.Loading)

    private var listJob: Job? = null
    private var detailJob: Job? = null

    private val listFlow = combine(
        appsState,
        filterState,
        pageState,
        loadingState,
        errorState,
    ) { apps, filter, pageSnap, flags, err ->
        MessagesUiState(
            apps = apps,
            selectedAppId = filter.appId,
            unreadOnly = filter.unreadOnly,
            items = pageSnap.items,
            page = pageSnap.page,
            totalPages = pageSnap.totalPages,
            total = pageSnap.total,
            unreadCount = pageSnap.unreadCount,
            loading = flags.loading,
            loadingMore = flags.loadingMore,
            errorMessage = err.first,
            casNeedsRenew = err.second,
        )
    }

    val uiState: StateFlow<MessagesUiState> = combine(
        listFlow,
        selectedMessageState,
        detailLoadState,
    ) { list, selected, detailState ->
        list.copy(
            selectedMessage = selected,
            detailLoadState = detailState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MessagesUiState(),
    )

    init {
        viewModelScope.launch {
            refresh()
        }
    }

    fun refresh() {
        viewModelScope.launch {
            runCatching { repo.loadMessageApps() }
                .onSuccess { appsState.value = it }
            loadPage(page = 1, append = false)
        }
    }

    fun selectApp(appId: String?) {
        if (filterState.value.appId == appId) return
        filterState.value = filterState.value.copy(appId = appId)
        loadPage(page = 1, append = false)
    }

    fun toggleUnreadOnly() {
        filterState.value = filterState.value.copy(unreadOnly = !filterState.value.unreadOnly)
        loadPage(page = 1, append = false)
    }

    fun loadMore() {
        val current = pageState.value
        val flags = loadingState.value
        if (flags.loading || flags.loadingMore || current.page >= current.totalPages) return
        loadPage(page = current.page + 1, append = true)
    }

    fun openMessage(item: MessageItem) {
        selectedMessageState.value = item
        val id = item.id
        if (id.isNullOrBlank()) {
            detailLoadState.value = MessageDetailLoadState.Error(appString(R.string.ui_messages_012))
            return
        }
        fetchDetail(item, forceRefresh = false)
    }

    fun refreshSelectedDetail() {
        val item = selectedMessageState.value ?: return
        if (item.id.isNullOrBlank()) return
        fetchDetail(item, forceRefresh = true)
    }

    fun closeMessageDetail() {
        detailJob?.cancel()
        detailJob = null
        selectedMessageState.value = null
    }

    /** 详情里的跳转链接交给系统浏览器；消息中心不内嵌 WebView。 */
    fun openMessageLink(url: String?, context: Context) {
        val clean = url?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val resolved = repo.resolvePortalUrl(clean) ?: clean
        if (!openExternalUrl(context, resolved)) {
            errorState.value = appString(R.string.ui_library_046) to false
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
            val filter = filterState.value
            runCatching {
                repo.loadMessagePage(
                    page = page,
                    pageSize = PAGE_SIZE,
                    appId = filter.appId,
                    unreadOnly = filter.unreadOnly,
                )
            }.onSuccess { result ->
                val merged = if (append) {
                    (pageState.value.items + result.items).distinctBy { it.id ?: it.msgId ?: it.hashCode().toString() }
                } else {
                    result.items
                }
                pageState.value = PageSnapshot(
                    items = merged,
                    page = result.page,
                    totalPages = result.totalPages,
                    total = result.total,
                    unreadCount = result.unreadCount,
                )
            }.onFailure { err ->
                errorState.value = (err.message ?: appString(R.string.ui_messages_013)) to
                    (err is UpstreamException.SessionExpired)
            }
            loadingState.value = loadingState.value.copy(loading = false, loadingMore = false)
        }
    }

    private fun fetchDetail(item: MessageItem, forceRefresh: Boolean) {
        val id = item.id ?: return
        detailJob?.cancel()
        detailLoadState.value = MessageDetailLoadState.Loading
        detailJob = viewModelScope.launch {
            runCatching {
                repo.loadMessageDetail(id = id, msgId = item.msgId, appId = item.appId)
            }.onSuccess { detail ->
                if (selectedMessageState.value?.id == id) {
                    detailLoadState.value = MessageDetailLoadState.Loaded(detail)
                }
            }.onFailure { err ->
                if (selectedMessageState.value?.id == id) {
                    detailLoadState.value = MessageDetailLoadState.Error(
                        message = err.message ?: appString(R.string.ui_messages_014),
                        sessionExpired = err is UpstreamException.SessionExpired,
                    )
                }
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
