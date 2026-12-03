package com.acgurl.cucbell.ui.campus

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.NoticeAttachment
import com.acgurl.cucbell.parsing.NoticeItem
import com.acgurl.cucbell.sync.CampusRepository
import com.acgurl.cucbell.ui.todos.openExternalUrl
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 校园服务聚合页 ViewModel：汇总校园卡、校园网与最新校园公告快照。
 */
class CampusViewModel(application: Application) : AndroidViewModel(application) {

    data class CampusUiState(
        val snapshot: CampusRepository.CampusSnapshot = CampusRepository.CampusSnapshot(),
        val refreshing: Boolean = false,
        val statusMessage: String? = null,
        val selectedNotice: NoticeItem? = null,
        val detailLoadState: NoticeDetailLoadState = NoticeDetailLoadState.Loading,
    )

    private val refreshingState = MutableStateFlow(false)
    private val statusMessageState = MutableStateFlow<String?>(null)
    private val selectedNoticeState = MutableStateFlow<NoticeItem?>(null)
    private val detailLoadState = MutableStateFlow<NoticeDetailLoadState>(NoticeDetailLoadState.Loading)
    private var detailJob: Job? = null

    private val repo = AppGraph.campusRepository

    val uiState: StateFlow<CampusUiState> = combine(
        repo.snapshot,
        refreshingState,
        statusMessageState,
        selectedNoticeState,
        detailLoadState,
    ) { snapshot, refreshing, message, selectedNotice, detailState ->
        CampusUiState(
            snapshot = snapshot,
            refreshing = refreshing,
            statusMessage = message,
            selectedNotice = selectedNotice,
            detailLoadState = detailState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CampusUiState(),
    )

    init {
        viewModelScope.launch {
            repo.ensureLoaded()
            repo.refreshOverviewIfStale()
        }
    }

    fun refresh() {
        if (refreshingState.value) return
        viewModelScope.launch {
            refreshingState.value = true
            statusMessageState.value = null
            runCatching { repo.refreshOverview(force = true) }
                .onSuccess { report ->
                    statusMessageState.value = when {
                        report.hasCasExpired -> "部分服务会话已过期，请点击上方横幅续期"
                        report.errorSummary != null -> "部分更新失败：${report.errorSummary}"
                        else -> "校园服务已刷新"
                    }
                }
                .onFailure { err ->
                    statusMessageState.value = "刷新失败：${err.message ?: "未知错误"}"
                }
            refreshingState.value = false
        }
    }

    fun openNotice(item: NoticeItem) {
        selectedNoticeState.value = item
        val id = item.id
        if (id.isNullOrBlank()) {
            detailLoadState.value = NoticeDetailLoadState.Error("该公告缺少编号，无法加载详情")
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
            statusMessageState.value = "未能打开该附件链接"
        }
    }

    fun openNoticeInBrowser(item: NoticeItem, context: Context) {
        val url = repo.noticeWebUrl(item)
        if (!openExternalUrl(context, url)) {
            statusMessageState.value = "未找到可用的浏览器"
        }
    }

    fun clearStatusMessage() {
        statusMessageState.value = null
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
                            message = err.message ?: "加载公告详情失败",
                            sessionExpired = err is UpstreamException.SessionExpired,
                        )
                    }
                }
        }
    }
}
