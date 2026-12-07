package com.acgurl.cucbell.ui.campus

import com.acgurl.cucbell.sync.*

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.NoticeAttachment
import com.acgurl.cucbell.parsing.NoticeItem
import com.acgurl.cucbell.sync.AcademicRepository
import com.acgurl.cucbell.sync.CampusRepository
import com.acgurl.cucbell.ui.todos.openExternalUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 校园服务聚合页 ViewModel：汇总校园卡、校园网、图书馆、考试、学业进度与最新校园公告快照。
 */
class CampusViewModel(application: Application) : AndroidViewModel(application) {

    data class CampusUiState(
        val snapshot: CampusRepository.CampusSnapshot = CampusRepository.CampusSnapshot(),
        val academicSnapshot: AcademicRepository.AcademicSnapshot = AcademicRepository.AcademicSnapshot(),
        val hasSavedInetCredentials: Boolean = false,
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
    private val academicRepo = AppGraph.academicRepository

    val uiState: StateFlow<CampusUiState> = combine(
        repo.snapshot,
        academicRepo.snapshot,
        repo.inetCredentialState,
        refreshingState,
        combine(statusMessageState, selectedNoticeState, detailLoadState) { msg, n, d -> Triple(msg, n, d) },
    ) { snapshot, academicSnap, inetCredState, refreshing, (message, selectedNotice, detailState) ->
        CampusUiState(
            snapshot = snapshot,
            academicSnapshot = academicSnap,
            hasSavedInetCredentials = inetCredState.hasCredentials,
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
            try {
                repo.ensureLoaded()
                academicRepo.ensureLoaded()
                coroutineScope {
                    val campusJob = async { repo.refreshOverviewIfStale() }
                    val examsJob = async { academicRepo.refreshExamsIfStale() }
                    campusJob.await()
                    examsJob.await()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // 首屏自动刷新失败不应让页面初始化崩溃：缓存与各分区错误态仍可展示
            }
        }
    }

    fun refresh() {
        if (refreshingState.value) return
        viewModelScope.launch {
            refreshingState.value = true
            statusMessageState.value = null
            runCatching {
                coroutineScope {
                    val campusDeferred = async { repo.refreshOverview(force = true) }
                    val examsDeferred = async { runCatching { academicRepo.refreshExams() } }
                    val report = campusDeferred.await()
                    val examsResult = examsDeferred.await()
                    report to examsResult
                }
            }
                .onSuccess { (report, examsResult) ->
                    val examErr = examsResult.exceptionOrNull()
                    val casExpired = report.hasCasExpired || examErr is UpstreamException.SessionExpired
                    val errParts = listOfNotNull(
                        report.errorSummary,
                        examErr?.takeIf { it !is UpstreamException.SessionExpired }?.let {
                            "考试：${it.message ?: "刷新失败"}"
                        },
                    )
                    statusMessageState.value = when {
                        casExpired -> "部分服务会话已过期，请点击上方横幅续期"
                        errParts.isNotEmpty() -> "部分更新失败：${errParts.joinToString("；")}"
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
