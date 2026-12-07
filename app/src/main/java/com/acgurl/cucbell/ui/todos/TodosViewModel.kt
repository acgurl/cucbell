package com.acgurl.cucbell.ui.todos

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.TodoUpload
import com.acgurl.cucbell.reminder.TodoLiveNotificationManager
import com.acgurl.cucbell.sync.TodoIngestor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 待办页 ViewModel（设计 §8.1 / M4）。
 */
class TodosViewModel(application: Application) : AndroidViewModel(application) {

    data class TodosUiState(
        val syncing: Boolean = false,
        val groups: Map<TodoIngestor.TodoGroup, List<TodoEntity>> = emptyMap(),
        val totalCount: Int = 0,
        val todoAlarmGradeEnabled: Boolean = false,
        val message: String? = null,
        val selectedTodo: TodoEntity? = null,
        val detailLoadState: TodoDetailLoadState = TodoDetailLoadState.Loading,
        val openingUploadId: Long? = null,
    )

    private val syncingState = MutableStateFlow(false)
    private val messageState = MutableStateFlow<String?>(null)
    private val selectedTodoIdState = MutableStateFlow<Long?>(null)
    private val selectedTodoFallback = MutableStateFlow<TodoEntity?>(null)
    private val detailLoadState = MutableStateFlow<TodoDetailLoadState>(TodoDetailLoadState.Loading)
    private val openingUploadIdState = MutableStateFlow<Long?>(null)
    private var detailJob: Job? = null

    private data class DetailSnapshot(
        val selectedId: Long?,
        val fallback: TodoEntity?,
        val loadState: TodoDetailLoadState,
        val openingUploadId: Long?,
    )

    private val detailFlow = combine(
        selectedTodoIdState,
        selectedTodoFallback,
        detailLoadState,
        openingUploadIdState,
    ) { selectedId, fallback, loadState, openingUploadId ->
        DetailSnapshot(selectedId, fallback, loadState, openingUploadId)
    }

    val uiState: StateFlow<TodosUiState> = combine(
        AppGraph.database.todoDao().observeAll(),
        AppGraph.settingsRepository.settings,
        syncingState,
        messageState,
        detailFlow,
    ) { todos, settings, syncing, msg, detail ->
        val selected = detail.selectedId?.let { id ->
            todos.firstOrNull { it.id == id } ?: detail.fallback
        }
        TodosUiState(
            syncing = syncing,
            groups = TodoIngestor.groupTodos(todos),
            totalCount = todos.size,
            todoAlarmGradeEnabled = settings.todoAlarmGrade,
            message = msg,
            selectedTodo = selected,
            detailLoadState = detail.loadState,
            openingUploadId = detail.openingUploadId,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TodosUiState(),
    )

    fun refresh(activityContext: Context?) {
        if (syncingState.value) return
        viewModelScope.launch {
            syncingState.value = true
            runCatching { AppGraph.syncCoordinator.fullSync(activityContext) }
                .onSuccess { report ->
                    messageState.value = report.errorSummary ?: "待办同步完成"
                }
                .onFailure { error ->
                    messageState.value = "同步失败：${error.message ?: "未知错误"}"
                }
            syncingState.value = false
        }
    }

    fun toggleImportant(todo: TodoEntity, activityContext: Context?) {
        viewModelScope.launch {
            val next = !todo.isImportant
            AppGraph.database.todoDao().setImportant(todo.id, next)
            val todoAlarmGrade = AppGraph.settingsRepository.current().todoAlarmGrade
            if (todoAlarmGrade) {
                AppGraph.alarmLedgerManager.reconcile(writeToSystem = false)
                if (activityContext != null) {
                    val dedupKey = "todo_${todo.id}_1h"
                    if (next) {
                        AppGraph.alarmLedgerManager.createSingle(dedupKey, activityContext)
                    } else {
                        AppGraph.alarmLedgerManager.dismissSingle(dedupKey, activityContext)
                    }
                }
            }
            messageState.value = if (next) {
                if (todoAlarmGrade) {
                    "已标记重要并同步闹钟提醒"
                } else {
                    "已标记重要（可在设置中开启「重要待办闹钟级提醒」）"
                }
            } else {
                "已取消重要标记"
            }
        }
    }

    fun openTodoById(todoId: Long) {
        if (todoId <= 0L) return
        viewModelScope.launch {
            val todo = AppGraph.database.todoDao().getById(todoId) ?: return@launch
            openTodoDetail(todo)
        }
    }

    fun showTodoInLiveIsland(todo: TodoEntity, context: Context) {
        val result = TodoLiveNotificationManager.postTodoReminder(
            context = context,
            todo = todo,
            offsetHours = null,
            liveUpdatesEnabled = true,
        )
        messageState.value = when {
            result.reason == "missing_post_notifications" -> "请先在系统设置中授予通知权限"
            result.reason == "expired_or_no_deadline" -> "该待办已截止或无截止时间，无法弹出实况小窗"
            !result.posted -> "弹出实况小窗失败，请检查系统通知设置"
            result.liveUpdateRequested && result.systemPromotedAllowed -> "已弹出到系统灵动岛 / 实况小窗"
            result.liveUpdateRequested -> "已弹出高优先级倒计时提醒（可在设置页开启系统实况通知权限）"
            else -> "已弹出高优先级倒计时提醒"
        }
    }

    fun openTodoDetail(todo: TodoEntity) {
        selectedTodoIdState.value = todo.id
        selectedTodoFallback.value = todo
        val cached = AppGraph.todoDetailRepository.cached(todo.id)
        if (cached != null) {
            detailJob?.cancel()
            detailLoadState.value = TodoDetailLoadState.Loaded(cached)
            return
        }
        fetchDetail(todo, forceRefresh = false)
    }

    fun refreshSelectedDetail() {
        val todo = uiState.value.selectedTodo ?: return
        fetchDetail(todo, forceRefresh = true)
    }

    fun closeTodoDetail() {
        detailJob?.cancel()
        detailJob = null
        selectedTodoIdState.value = null
        selectedTodoFallback.value = null
        openingUploadIdState.value = null
    }

    fun openUpload(upload: TodoUpload, context: Context) {
        if (openingUploadIdState.value != null) return
        viewModelScope.launch {
            openingUploadIdState.value = upload.id
            runCatching { AppGraph.todoDetailRepository.resolveUploadUrl(upload.id) }
                .onSuccess { url ->
                    if (!openExternalUrl(context, url)) {
                        messageState.value = "未找到可打开该附件的应用"
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    messageState.value = "打开附件失败：${error.message ?: "未知错误"}"
                }
            openingUploadIdState.value = null
        }
    }

    fun openTodoInBrowser(todo: TodoEntity, context: Context) {
        val url = AppGraph.todoDetailRepository.webUrl(todo)
        if (!openExternalUrl(context, url)) {
            messageState.value = "未找到可用的浏览器"
        }
    }

    private fun fetchDetail(todo: TodoEntity, forceRefresh: Boolean) {
        detailJob?.cancel()
        detailLoadState.value = TodoDetailLoadState.Loading
        detailJob = viewModelScope.launch {
            runCatching { AppGraph.todoDetailRepository.loadDetail(todo, forceRefresh = forceRefresh) }
                .onSuccess { detail ->
                    if (selectedTodoIdState.value == todo.id) {
                        detailLoadState.value = TodoDetailLoadState.Loaded(detail)
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    if (selectedTodoIdState.value == todo.id) {
                        val expired = error is UpstreamException.SessionExpired
                        detailLoadState.value = TodoDetailLoadState.Error(
                            message = error.message ?: "加载待办详情失败",
                            sessionExpired = expired,
                        )
                    }
                }
        }
    }

    fun clearMessage() {
        messageState.value = null
    }
}
