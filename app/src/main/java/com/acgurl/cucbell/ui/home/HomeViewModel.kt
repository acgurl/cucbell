package com.acgurl.cucbell.ui.home

import com.acgurl.cucbell.sync.*

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.data.db.AlarmLedgerEntity
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.SemesterEntity
import com.acgurl.cucbell.data.db.StudentProfileEntity
import com.acgurl.cucbell.data.db.SyncStateEntity
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.ExamItem
import com.acgurl.cucbell.parsing.TodoUpload
import com.acgurl.cucbell.reminder.ReminderHealth
import com.acgurl.cucbell.reminder.ReminderHealthInput
import com.acgurl.cucbell.reminder.TodoLiveNotificationManager
import com.acgurl.cucbell.sync.AcademicRepository
import com.acgurl.cucbell.sync.CampusRepository
import com.acgurl.cucbell.ui.todos.TodoDetailLoadState
import com.acgurl.cucbell.ui.todos.openExternalUrl
import com.acgurl.cucbell.util.Dates
import com.acgurl.cucbell.util.catchingNonCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

/**
 * 首页 ViewModel（设计 §8.1）：完全由 Room 响应式流驱动，离线开屏即可展示缓存。
 */
class HomeViewModel(application: Application) : AndroidViewModel(application) {

    data class HomeUiState(
        val syncing: Boolean = false,
        val statusMessage: String? = null,
        val profile: StudentProfileEntity? = null,
        val semester: SemesterEntity? = null,
        val currentWeek: Int = 0,
        val todayEvents: List<ClassEventEntity> = emptyList(),
        val currentClass: ClassEventEntity? = null,
        val nextClass: ClassEventEntity? = null,
        val tomorrowFirstClass: ClassEventEntity? = null,
        val nextAlarm: AlarmLedgerEntity? = null,
        val writtenAlarmCount: Int = 0,
        val pendingAlarmCount: Int = 0,
        val upcomingTodos: List<TodoEntity> = emptyList(),
        val activeTodoCount: Int = 0,
        val overdueTodoCount: Int = 0,
        val bkjwLastSync: Long? = null,
        val lmsLastSync: Long? = null,
        val needsRenew: Boolean = false,
        val lastSyncError: String? = null,
        val selectedTodo: TodoEntity? = null,
        val detailLoadState: TodoDetailLoadState = TodoDetailLoadState.Loading,
        val openingUploadId: Long? = null,
        val campusSnapshot: CampusRepository.CampusSnapshot = CampusRepository.CampusSnapshot(),
        val hasSavedInetCredentials: Boolean = false,
        val academicSnapshot: AcademicRepository.AcademicSnapshot = AcademicRepository.AcademicSnapshot(),
        val upcomingExams: List<ExamItem> = emptyList(),
        /** 后台同步已多少小时没有成功运行；为空表示后台运行正常（或尚未观察到异常）。 */
        val backgroundStaleHours: Int? = null,
    )

    private val syncingState = MutableStateFlow(false)
    private val statusMessageState = MutableStateFlow<String?>(null)
    private val backgroundStaleState = MutableStateFlow<Int?>(null)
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
        val backgroundStaleHours: Int?,
    )

    private val detailFlow = combine(
        selectedTodoIdState,
        selectedTodoFallback,
        detailLoadState,
        openingUploadIdState,
        backgroundStaleState,
    ) { selectedId, fallback, loadState, openingUploadId, backgroundStaleHours ->
        DetailSnapshot(selectedId, fallback, loadState, openingUploadId, backgroundStaleHours)
    }

    private val db = AppGraph.database

    /** 分钟级时钟：首页「当前课 / 下一节课」与跨零点日期滚动都由它驱动。 */
    private val clockFlow = flow {
        while (true) {
            emit(LocalDateTime.now())
            delay(CLOCK_TICK_MILLIS)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val coreFlow = clockFlow
        .map { it.toLocalDate() }
        .distinctUntilChanged()
        .flatMapLatest { today ->
            val todayDateStr = Dates.format(today)
            val tomorrowDateStr = Dates.format(today.plusDays(1))
            combine(
                db.studentProfileDao().observeProfile(),
                db.semesterDao().observeCurrent(),
                db.classEventDao().observeInDateRange(todayDateStr, tomorrowDateStr),
                db.todoDao().observeAll(),
                db.alarmLedgerDao().observeAll(),
            ) { profile, semester, rangeEvents, todos, ledger ->
                CoreSnapshot(profile, semester, rangeEvents, todos, ledger)
            }
        }

    /**
     * 首页只消费校园概览中的少数字段；投影后 distinct，避免卡流水/公告栏目等变化
     * 推动整页重算。
     */
    private val campusQuickFlow = AppGraph.campusRepository.snapshot
        .map { snap ->
            CampusRepository.CampusSnapshot(
                cardAccount = snap.cardAccount,
                inetLoggedIn = snap.inetLoggedIn,
                inetHome = snap.inetHome,
                latestNotices = snap.latestNotices,
                noticesTotal = snap.noticesTotal,
                libraryOverview = snap.libraryOverview,
                classroomBuildings = snap.classroomBuildings,
            )
        }
        .distinctUntilChanged()

    private val academicQuickFlow = AppGraph.academicRepository.snapshot
        .map { snap ->
            AcademicRepository.AcademicSnapshot(
                grades = snap.grades,
                examSnapshot = snap.examSnapshot,
            )
        }
        .distinctUntilChanged()

    private val syncMetaFlow = combine(
        db.syncStateDao().observeAll(),
        syncingState,
        statusMessageState,
        combine(
            campusQuickFlow,
            AppGraph.campusRepository.inetCredentialState,
        ) { campusSnap, inetCredState -> campusSnap to inetCredState.hasCredentials },
        academicQuickFlow,
    ) { states, syncing, statusMsg, (campusSnap, hasSavedInet), academicSnap ->
        SyncMetaSnapshot(states.associateBy { it.key }, syncing, statusMsg, campusSnap, hasSavedInet, academicSnap)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        coreFlow,
        syncMetaFlow,
        detailFlow,
        clockFlow,
    ) { core, meta, detail, nowDateTime ->
        val stateMap = meta.stateMap
        val syncing = meta.syncing
        val statusMsg = meta.statusMsg
        val campusSnap = meta.campusSnap
        val academicSnap = meta.academicSnap
        val nowEpoch = nowDateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val nowTime = nowDateTime.toLocalTime()
        val today = nowDateTime.toLocalDate()
        val todayDateStr = Dates.format(today)
        val tomorrowDateStr = Dates.format(today.plusDays(1))

        val currentWeek = core.semester?.termStart?.let { Dates.parse(it) }
            ?.let { Dates.weekNumberOf(today, it) } ?: 0

        val todayEvents = core.rangeEvents.filter { it.date == todayDateStr }
        val tomorrowFirstClass = core.rangeEvents.firstOrNull { it.date == tomorrowDateStr }

        val currentClass = todayEvents.firstOrNull { ev ->
            val start = Dates.parseLocalTime(ev.startTime)
            val end = Dates.parseLocalTime(ev.endTime)
            start != null && end != null && !nowTime.isBefore(start) && nowTime.isBefore(end)
        }
        val nextClass = todayEvents.firstOrNull { ev ->
            val start = Dates.parseLocalTime(ev.startTime)
            start != null && start.isAfter(nowTime)
        }

        val upcomingActiveAlarms = core.ledger.filter {
            (it.status == AlarmLedgerEntity.STATUS_WRITTEN || it.status == AlarmLedgerEntity.STATUS_PENDING) &&
                (it.type == AlarmLedgerEntity.TYPE_WEEKLY_EARLY_EIGHT || it.triggerAtEpoch > nowEpoch)
        }
        val nextAlarm = upcomingActiveAlarms.minByOrNull { it.triggerAtEpoch }

        val activeTodos = core.todos.filter { it.endAtEpoch == null || it.endAtEpoch > nowEpoch }
        val overdueTodoCount = core.todos.count { it.endAtEpoch != null && it.endAtEpoch <= nowEpoch }
        val selectedTodo = detail.selectedId?.let { id ->
            core.todos.firstOrNull { it.id == id } ?: detail.fallback
        }

        val fourteenDaysLater = nowEpoch + 14L * 86_400_000L
        val upcomingExams = academicSnap.examSnapshot?.exams.orEmpty()
            .filter { exam ->
                val notEnded = exam.endAtEpoch == null || exam.endAtEpoch > nowEpoch
                val within14Days = exam.startAtEpoch == null || exam.startAtEpoch <= fourteenDaysLater
                notEnded && within14Days
            }

        HomeUiState(
            syncing = syncing,
            statusMessage = statusMsg,
            profile = core.profile,
            semester = core.semester,
            currentWeek = currentWeek,
            todayEvents = todayEvents,
            currentClass = currentClass,
            nextClass = nextClass,
            tomorrowFirstClass = tomorrowFirstClass,
            nextAlarm = nextAlarm,
            writtenAlarmCount = upcomingActiveAlarms.count { it.status == AlarmLedgerEntity.STATUS_WRITTEN },
            pendingAlarmCount = upcomingActiveAlarms.count { it.status == AlarmLedgerEntity.STATUS_PENDING },
            upcomingTodos = activeTodos.take(5),
            activeTodoCount = activeTodos.size,
            overdueTodoCount = overdueTodoCount,
            bkjwLastSync = stateMap[SyncStateEntity.KEY_BKJW_LAST_SYNC]?.value?.toLongOrNull(),
            lmsLastSync = stateMap[SyncStateEntity.KEY_LMS_LAST_SYNC]?.value?.toLongOrNull(),
            needsRenew = (stateMap[SyncStateEntity.KEY_NEEDS_RENEW]?.value == "true") ||
                campusSnap.casNeedsRenew ||
                academicSnap.casNeedsRenew,
            lastSyncError = stateMap[SyncStateEntity.KEY_LAST_ERROR]?.value,
            selectedTodo = selectedTodo,
            detailLoadState = detail.loadState,
            openingUploadId = detail.openingUploadId,
            campusSnapshot = campusSnap,
            hasSavedInetCredentials = meta.hasSavedInetCredentials,
            academicSnapshot = academicSnap,
            upcomingExams = upcomingExams,
            backgroundStaleHours = detail.backgroundStaleHours,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    init {
        refreshBackgroundHealth()
    }

    /**
     * 后台同步是否长时间没跑。系统拦掉后台任务时不会报错，只会「不执行」，
     * 现有的连续失败计数对此无感，只能靠上次后台成功同步的时刻看出来。
     */
    fun refreshBackgroundHealth() {
        viewModelScope.launch {
            val state = AppGraph.reminderPersistence.load()
            val settings = AppGraph.settingsRepository.current()
            val loggedIn = withContext(Dispatchers.IO) {
                AppGraph.cookieStore.ensureLoaded()
                AppGraph.cookieStore.hasSsoToken()
            }
            val now = System.currentTimeMillis()
            val input = ReminderHealthInput(
                loggedIn = loggedIn,
                notificationsEnabled = settings.notificationsEnabled,
                notificationGranted = true,
                liveUpdateSupported = false,
                liveUpdateAllowed = false,
                batteryUnrestricted = true,
                syncIntervalHours = settings.syncIntervalHours,
                lastBackgroundSyncAt = state.lastBackgroundSyncAt,
            )
            backgroundStaleState.value = if (ReminderHealth.backgroundStale(input, now)) {
                (((now - state.lastBackgroundSyncAt) / 3_600_000L).coerceAtLeast(1L)).toInt()
            } else {
                null
            }
        }
    }

    fun refresh(activityContext: Context?) {
        if (syncingState.value) return
        viewModelScope.launch {
            syncingState.value = true
            statusMessageState.value = null
            catchingNonCancellation {
                coroutineScope {
                    val mainSync = async { AppGraph.syncCoordinator.fullSync(activityContext) }
                    val campusSync = async {
                        catchingNonCancellation { AppGraph.campusRepository.refreshOverview(force = true) }
                    }
                    val examsSync = async {
                        catchingNonCancellation { AppGraph.academicRepository.refreshExams() }
                    }
                    campusSync.await()
                    examsSync.await()
                    mainSync.await()
                }
            }
                .onSuccess { report ->
                    statusMessageState.value = when {
                        report.needsRenew -> appString(R.string.ui_home_037)
                        report.errorSummary != null -> appString(R.string.ui_home_038, report.errorSummary ?: "")
                        else -> appString(R.string.ui_home_039)
                    }
                }
                .onFailure { error ->
                    statusMessageState.value = appString(R.string.ui_home_040, error.message ?: appString(R.string.ui_academic_051))
                }
            syncingState.value = false
        }
    }

    fun flushPendingAlarms(activityContext: Context) {
        viewModelScope.launch {
            val count = AppGraph.alarmLedgerManager.flushPendingAlarms(activityContext)
            statusMessageState.value = if (count > 0) {
                appString(R.string.ui_home_041, count)
            } else {
                appString(R.string.ui_home_042)
            }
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
        fetchTodoDetail(todo, forceRefresh = false)
    }

    fun refreshSelectedDetail() {
        val todo = uiState.value.selectedTodo ?: return
        fetchTodoDetail(todo, forceRefresh = true)
    }

    fun closeTodoDetail() {
        detailJob?.cancel()
        detailJob = null
        selectedTodoIdState.value = null
        selectedTodoFallback.value = null
        openingUploadIdState.value = null
    }

    fun toggleTodoImportant(todo: TodoEntity, activityContext: Context?) {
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
            statusMessageState.value = if (next) {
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

    fun openUpload(upload: TodoUpload, context: Context) {
        if (openingUploadIdState.value != null) return
        viewModelScope.launch {
            openingUploadIdState.value = upload.id
            runCatching { AppGraph.todoDetailRepository.resolveUploadUrl(upload.id) }
                .onSuccess { url ->
                    if (!openExternalUrl(context, url)) {
                        statusMessageState.value = appString(R.string.ui_home_046)
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    statusMessageState.value = appString(R.string.ui_home_047, error.message ?: appString(R.string.ui_academic_051))
                }
            openingUploadIdState.value = null
        }
    }

    fun openTodoInBrowser(todo: TodoEntity, context: Context) {
        val url = AppGraph.todoDetailRepository.webUrl(todo)
        if (!openExternalUrl(context, url)) {
            statusMessageState.value = appString(R.string.ui_campus_052)
        }
    }

    fun showTodoInLiveIsland(todo: TodoEntity, context: Context) {
        val result = TodoLiveNotificationManager.postTodoReminder(
            context = context,
            todo = todo,
            offsetHours = null,
            liveUpdatesEnabled = true,
        )
        statusMessageState.value = when {
            result.reason == "missing_post_notifications" -> appString(R.string.ui_exams_026)
            result.reason == "expired_or_no_deadline" -> appString(R.string.ui_home_048)
            !result.posted -> appString(R.string.ui_exams_028)
            result.liveUpdateRequested && result.systemPromotedAllowed -> appString(R.string.ui_home_049)
            result.liveUpdateRequested -> appString(R.string.ui_home_050)
            else -> appString(R.string.ui_home_051)
        }
    }

    private fun fetchTodoDetail(todo: TodoEntity, forceRefresh: Boolean) {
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
                        detailLoadState.value = TodoDetailLoadState.Error(
                            message = error.message ?: appString(R.string.ui_home_052),
                            sessionExpired = error is UpstreamException.SessionExpired,
                        )
                    }
                }
        }
    }

    fun showExamInLiveIsland(exam: ExamItem, context: Context) {
        viewModelScope.launch {
            val liveEnabled = AppGraph.settingsRepository.current().todoLiveUpdatesEnabled
            val result = TodoLiveNotificationManager.postExamReminder(
                context = context,
                exam = exam,
                liveUpdatesEnabled = liveEnabled,
            )
            statusMessageState.value = when {
                result.reason == "missing_post_notifications" -> appString(R.string.ui_exams_026)
                result.reason == "expired_or_no_time" -> appString(R.string.ui_exams_027)
                !result.posted -> appString(R.string.ui_exams_028)
                result.liveUpdateRequested && result.systemPromotedAllowed -> appString(R.string.ui_exams_029)
                else -> appString(R.string.ui_exams_030)
            }
        }
    }

    fun clearStatusMessage() {
        statusMessageState.value = null
    }

    private data class SyncMetaSnapshot(
        val stateMap: Map<String, SyncStateEntity>,
        val syncing: Boolean,
        val statusMsg: String?,
        val campusSnap: CampusRepository.CampusSnapshot,
        val hasSavedInetCredentials: Boolean,
        val academicSnap: AcademicRepository.AcademicSnapshot,
    )

    private data class CoreSnapshot(
        val profile: StudentProfileEntity?,
        val semester: SemesterEntity?,
        val rangeEvents: List<ClassEventEntity>,
        val todos: List<TodoEntity>,
        val ledger: List<AlarmLedgerEntity>,
    )

    private companion object {
        const val CLOCK_TICK_MILLIS = 60_000L
    }
}
