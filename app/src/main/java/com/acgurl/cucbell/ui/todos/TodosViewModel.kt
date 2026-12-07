package com.acgurl.cucbell.ui.todos

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.PortalAdminTodo
import com.acgurl.cucbell.parsing.TodoUpload
import com.acgurl.cucbell.reminder.TodoLiveNotificationManager
import com.acgurl.cucbell.sync.AdminTodoRepository
import com.acgurl.cucbell.sync.TodoIngestor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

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

    /** 行政待办为独立只读分区，不参与 Room 待办表与提醒档位计算。 */
    val adminSnapshot: StateFlow<AdminTodoRepository.Snapshot> = AppGraph.adminTodoRepository.snapshot

    init {
        viewModelScope.launch {
            AppGraph.adminTodoRepository.refreshIfStale()
        }
    }

    fun refresh(activityContext: Context?) {
        if (syncingState.value) return
        viewModelScope.launch {
            syncingState.value = true
            val adminDeferred = async {
                runCatching { AppGraph.adminTodoRepository.refreshIfStale(force = true) }.getOrNull()
            }
            runCatching { AppGraph.syncCoordinator.fullSync(activityContext) }
                .onSuccess { report ->
                    val admin = adminDeferred.await()
                    messageState.value = report.errorSummary
                        ?: admin?.error?.let { appString(R.string.todos_admin_error, it) }
                        ?: appString(R.string.ui_todos_005)
                }
                .onFailure { error ->
                    adminDeferred.await()
                    messageState.value = appString(R.string.ui_home_040, error.message ?: appString(R.string.ui_academic_051))
                }
            syncingState.value = false
        }
    }

    /** 打开行政待办的学校页面（外部浏览器，遵循只读边界，不在 App 内调用写接口）。 */
    fun openAdminTodo(todo: PortalAdminTodo, context: Context) {
        val url = AppGraph.portalClient.resolveUrl(todo.url)
        if (url == null || !openExternalUrl(context, url)) {
            messageState.value = appString(R.string.todos_admin_open_failed)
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
                    appString(R.string.ui_home_043)
                } else {
                    appString(R.string.ui_home_044)
                }
            } else {
                appString(R.string.ui_home_045)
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
            result.reason == "missing_post_notifications" -> appString(R.string.ui_exams_026)
            result.reason == "expired_or_no_deadline" -> appString(R.string.ui_home_048)
            !result.posted -> appString(R.string.ui_exams_028)
            result.liveUpdateRequested && result.systemPromotedAllowed -> appString(R.string.ui_home_049)
            result.liveUpdateRequested -> appString(R.string.ui_home_050)
            else -> appString(R.string.ui_home_051)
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
                        messageState.value = appString(R.string.ui_home_046)
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    messageState.value = appString(R.string.ui_home_047, error.message ?: appString(R.string.ui_academic_051))
                }
            openingUploadIdState.value = null
        }
    }

    fun openTodoInBrowser(todo: TodoEntity, context: Context) {
        val url = AppGraph.todoDetailRepository.webUrl(todo)
        if (!openExternalUrl(context, url)) {
            messageState.value = appString(R.string.ui_campus_052)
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
                            message = error.message ?: appString(R.string.ui_home_052),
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
