package com.acgurl.cucbell.ui.campus

import com.acgurl.cucbell.sync.*

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.parsing.LibraryDatabase
import com.acgurl.cucbell.parsing.LibraryDatabaseDetail
import com.acgurl.cucbell.parsing.LibraryNewsItem
import com.acgurl.cucbell.parsing.LibraryOverview
import com.acgurl.cucbell.parsing.LibrarySeatBreach
import com.acgurl.cucbell.parsing.LibrarySeatRecord
import com.acgurl.cucbell.parsing.LibrarySeatRecords
import com.acgurl.cucbell.parsing.LibrarySpaceAvailability
import com.acgurl.cucbell.parsing.LibrarySpaceRecords
import com.acgurl.cucbell.ui.todos.openExternalUrl
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

enum class LibraryTab {
    NEWS,
    DATABASES,
    SEATS,
    BOOKS,
}

sealed interface DatabaseDetailLoadState {
    data object Loading : DatabaseDetailLoadState
    data class Loaded(val detail: LibraryDatabaseDetail) : DatabaseDetailLoadState
    data class Error(val message: String) : DatabaseDetailLoadState
}

sealed interface SeatRecordsLoadState {
    data object Idle : SeatRecordsLoadState
    data object Loading : SeatRecordsLoadState
    data class Loaded(val records: LibrarySeatRecords) : SeatRecordsLoadState
    data class Error(val message: String) : SeatRecordsLoadState
}

/** 座位预约页内的「座位 / 空间」二级切换。 */
enum class SeatBoardTab {
    SEAT,
    SPACE,
}

sealed interface SpaceRecordsLoadState {
    data object Idle : SpaceRecordsLoadState
    data object Loading : SpaceRecordsLoadState
    data class Loaded(val records: LibrarySpaceRecords) : SpaceRecordsLoadState
    data class Error(val message: String) : SpaceRecordsLoadState
}

sealed interface SpaceAvailabilityLoadState {
    data object Idle : SpaceAvailabilityLoadState
    data object Loading : SpaceAvailabilityLoadState
    data class Loaded(val availability: LibrarySpaceAvailability) : SpaceAvailabilityLoadState
    data class Error(val message: String) : SpaceAvailabilityLoadState
}

/**
 * 智慧图书馆 ViewModel（实时在馆人数/空座/室温 + 馆内资讯 + 数据库导航 + 我的座位预约）。
 */
class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    data class LibraryUiState(
        val activeTab: LibraryTab = LibraryTab.NEWS,
        val overview: LibraryOverview? = null,
        val updatedAt: Long? = null,
        val refreshing: Boolean = false,
        val newsItems: List<LibraryNewsItem> = emptyList(),
        val newsPage: Int = 1,
        val newsTotalPages: Int = 1,
        val loadingMoreNews: Boolean = false,
        val databases: List<LibraryDatabase> = emptyList(),
        val databasesLoaded: Boolean = false,
        val dbSearchQuery: String = "",
        val filteredDatabases: List<LibraryDatabase> = emptyList(),
        val selectedDatabase: LibraryDatabase? = null,
        val detailLoadState: DatabaseDetailLoadState = DatabaseDetailLoadState.Loading,
        val seatRecordsState: SeatRecordsLoadState = SeatRecordsLoadState.Idle,
        val loadingMoreSeatRecords: Boolean = false,
        val seatBoardTab: SeatBoardTab = SeatBoardTab.SEAT,
        val spaceRecordsState: SpaceRecordsLoadState = SpaceRecordsLoadState.Idle,
        val spaceAvailabilityState: SpaceAvailabilityLoadState = SpaceAvailabilityLoadState.Idle,
        val statusMessage: String? = null,
    )

    private val activeTabState = MutableStateFlow(LibraryTab.NEWS)
    private val refreshingState = MutableStateFlow(false)
    private val newsItemsState = MutableStateFlow<List<LibraryNewsItem>>(emptyList())
    private val newsPageState = MutableStateFlow(1)
    private val newsTotalPagesState = MutableStateFlow(1)
    private val loadingMoreNewsState = MutableStateFlow(false)
    private val databasesState = MutableStateFlow<List<LibraryDatabase>>(emptyList())
    private val databasesLoadedState = MutableStateFlow(false)
    private val dbSearchQueryState = MutableStateFlow("")
    private val selectedDbState = MutableStateFlow<LibraryDatabase?>(null)
    private val detailLoadState = MutableStateFlow<DatabaseDetailLoadState>(DatabaseDetailLoadState.Loading)
    private val seatRecordsState = MutableStateFlow<SeatRecordsLoadState>(SeatRecordsLoadState.Idle)
    private val loadingMoreSeatRecordsState = MutableStateFlow(false)
    private val seatBoardTabState = MutableStateFlow(SeatBoardTab.SEAT)
    private val spaceRecordsState = MutableStateFlow<SpaceRecordsLoadState>(SpaceRecordsLoadState.Idle)
    private val spaceAvailabilityState = MutableStateFlow<SpaceAvailabilityLoadState>(SpaceAvailabilityLoadState.Idle)
    private val statusMessageState = MutableStateFlow<String?>(null)

    private val repo = AppGraph.campusRepository

    private data class NewsSlice(
        val items: List<LibraryNewsItem>,
        val page: Int,
        val totalPages: Int,
        val loadingMore: Boolean,
    )

    private data class DbSlice(
        val databases: List<LibraryDatabase>,
        val loaded: Boolean,
        val query: String,
        val selected: LibraryDatabase?,
        val detailState: DatabaseDetailLoadState,
    )

    private val newsFlow = combine(
        newsItemsState,
        newsPageState,
        newsTotalPagesState,
        loadingMoreNewsState,
    ) { items, page, totalPages, loadingMore ->
        NewsSlice(items, page, totalPages, loadingMore)
    }

    private val dbFlow = combine(
        databasesState,
        databasesLoadedState,
        dbSearchQueryState,
        selectedDbState,
        detailLoadState,
    ) { databases, loaded, query, selected, detailState ->
        DbSlice(databases, loaded, query, selected, detailState)
    }

    private data class CoreSlice(
        val activeTab: LibraryTab,
        val refreshing: Boolean,
        val news: NewsSlice,
    )

    private val coreFlow = combine(
        activeTabState,
        refreshingState,
        newsFlow,
    ) { tab, refreshing, news ->
        CoreSlice(tab, refreshing, news)
    }

    private data class SeatBoardSlice(
        val tab: SeatBoardTab,
        val records: SeatRecordsLoadState,
        val loadingMore: Boolean,
        val spaceRecords: SpaceRecordsLoadState,
        val spaceAvailability: SpaceAvailabilityLoadState,
    )

    private val seatBoardFlow = combine(
        seatBoardTabState,
        seatRecordsState,
        loadingMoreSeatRecordsState,
        spaceRecordsState,
        spaceAvailabilityState,
    ) { tab, records, loadingMore, spaceRecords, spaceAvailability ->
        SeatBoardSlice(tab, records, loadingMore, spaceRecords, spaceAvailability)
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        repo.snapshot,
        coreFlow,
        combine(dbFlow, seatBoardFlow) { d, seat -> Pair(d, seat) },
        statusMessageState,
    ) { snap, core, (db, seat), statusMsg ->
        val q = db.query.trim()
        val filtered = if (q.isEmpty()) {
            db.databases
        } else {
            db.databases.filter {
                it.name.contains(q, ignoreCase = true) ||
                    it.aliases.orEmpty().contains(q, ignoreCase = true) ||
                    it.disciplines.orEmpty().contains(q, ignoreCase = true)
            }
        }
        LibraryUiState(
            activeTab = core.activeTab,
            overview = snap.libraryOverview,
            updatedAt = snap.libraryUpdatedAt,
            refreshing = core.refreshing,
            newsItems = core.news.items,
            newsPage = core.news.page,
            newsTotalPages = core.news.totalPages,
            loadingMoreNews = core.news.loadingMore,
            databases = db.databases,
            databasesLoaded = db.loaded,
            dbSearchQuery = db.query,
            filteredDatabases = filtered,
            selectedDatabase = db.selected,
            detailLoadState = db.detailState,
            seatRecordsState = seat.records,
            loadingMoreSeatRecords = seat.loadingMore,
            seatBoardTab = seat.tab,
            spaceRecordsState = seat.spaceRecords,
            spaceAvailabilityState = seat.spaceAvailability,
            statusMessage = statusMsg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState(),
    )

    init {
        viewModelScope.launch {
            repo.ensureLoaded()
            refresh()
        }
    }

    fun selectTab(tab: LibraryTab) {
        activeTabState.value = tab
        if (tab == LibraryTab.DATABASES && !databasesLoadedState.value) {
            loadDatabases()
        }
        if (tab == LibraryTab.SEATS && seatRecordsState.value is SeatRecordsLoadState.Idle &&
            !loadingMoreSeatRecordsState.value
        ) {
            loadSeatRecords()
        }
    }

    /** 切换「座位 / 空间」二级视图；首次进入空间视图时按需加载记录与余量。 */
    fun selectSeatBoard(tab: SeatBoardTab) {
        seatBoardTabState.value = tab
        if (tab == SeatBoardTab.SPACE) {
            if (spaceRecordsState.value is SpaceRecordsLoadState.Idle) {
                loadSpaceRecords()
            }
            if (spaceAvailabilityState.value is SpaceAvailabilityLoadState.Idle) {
                loadSpaceAvailability()
            }
        }
    }

    fun updateDbSearch(query: String) {
        dbSearchQueryState.value = query
    }

    fun refresh() {
        if (refreshingState.value) return
        viewModelScope.launch {
            refreshingState.value = true
            statusMessageState.value = null
            val errs = mutableListOf<String>()
            coroutineScope {
                val overviewJob = async { runCatching { repo.refreshLibraryOverview() } }
                val newsJob = async { runCatching { repo.loadLibraryNews(page = 1, pageSize = 15) } }
                val dbJob = if (activeTabState.value == LibraryTab.DATABASES || databasesLoadedState.value) {
                    async { runCatching { repo.loadLibraryDatabases() } }
                } else {
                    null
                }
                val onSeatTab = activeTabState.value == LibraryTab.SEATS
                val board = seatBoardTabState.value
                val loadSeat = (onSeatTab && board == SeatBoardTab.SEAT) ||
                    seatRecordsState.value is SeatRecordsLoadState.Loaded
                val seatJob = if (loadSeat) {
                    async { runCatching { repo.loadLibrarySeatRecords(page = 1, pageSize = SEAT_PAGE_SIZE) } }
                } else {
                    null
                }
                val loadSpace = onSeatTab && board == SeatBoardTab.SPACE
                val spaceRecordsJob = if (loadSpace) {
                    async { runCatching { repo.loadLibrarySpaceRecords(page = 1, pageSize = SPACE_PAGE_SIZE) } }
                } else {
                    null
                }
                val spaceAvailabilityJob = if (loadSpace) {
                    async { runCatching { repo.loadLibrarySpaceAvailability() } }
                } else {
                    null
                }

                overviewJob.await().onFailure { errs.add(appString(R.string.ui_library_037, it.message ?: appString(R.string.ui_library_036))) }
                newsJob.await()
                    .onSuccess { page ->
                        newsItemsState.value = page.items
                        newsPageState.value = page.page
                        newsTotalPagesState.value = page.totalPages
                    }
                    .onFailure { errs.add(appString(R.string.ui_library_038, it.message ?: appString(R.string.ui_library_036))) }
                dbJob?.await()
                    ?.onSuccess { list ->
                        databasesState.value = list
                        databasesLoadedState.value = true
                    }
                    ?.onFailure { errs.add(appString(R.string.ui_library_039, it.message ?: appString(R.string.ui_library_036))) }
                seatJob?.await()
                    ?.onSuccess { records ->
                        seatRecordsState.value = if (records == null) {
                            SeatRecordsLoadState.Error(appString(R.string.ui_library_040))
                        } else {
                            SeatRecordsLoadState.Loaded(records)
                        }
                    }
                    ?.onFailure { err ->
                        seatRecordsState.value = SeatRecordsLoadState.Error(
                            err.message ?: appString(R.string.ui_library_041),
                        )
                    }
                spaceRecordsJob?.await()
                    ?.onSuccess { records ->
                        spaceRecordsState.value = if (records == null) {
                            SpaceRecordsLoadState.Error(appString(R.string.ui_library_062))
                        } else {
                            SpaceRecordsLoadState.Loaded(records)
                        }
                    }
                    ?.onFailure { err ->
                        spaceRecordsState.value = SpaceRecordsLoadState.Error(
                            err.message ?: appString(R.string.ui_library_063),
                        )
                    }
                spaceAvailabilityJob?.await()
                    ?.onSuccess { availability ->
                        spaceAvailabilityState.value = if (availability == null) {
                            SpaceAvailabilityLoadState.Error(appString(R.string.ui_library_062))
                        } else {
                            SpaceAvailabilityLoadState.Loaded(availability)
                        }
                    }
                    ?.onFailure { err ->
                        spaceAvailabilityState.value = SpaceAvailabilityLoadState.Error(
                            err.message ?: appString(R.string.ui_library_064),
                        )
                    }
            }
            if (errs.isNotEmpty()) {
                statusMessageState.value = errs.joinToString("；")
            }
            refreshingState.value = false
        }
    }

    fun loadMoreNews() {
        if (loadingMoreNewsState.value || newsPageState.value >= newsTotalPagesState.value) return
        val nextPage = newsPageState.value + 1
        viewModelScope.launch {
            loadingMoreNewsState.value = true
            runCatching { repo.loadLibraryNews(page = nextPage, pageSize = 15) }
                .onSuccess { page ->
                    val merged = (newsItemsState.value + page.items).distinctBy { it.id }
                    newsItemsState.value = merged
                    newsPageState.value = page.page
                    newsTotalPagesState.value = page.totalPages
                }
                .onFailure { err ->
                    statusMessageState.value = appString(R.string.ui_library_042, err.message ?: appString(R.string.ui_academic_051))
                }
            loadingMoreNewsState.value = false
        }
    }

    private fun loadDatabases() {
        viewModelScope.launch {
            runCatching { repo.loadLibraryDatabases() }
                .onSuccess { list ->
                    databasesState.value = list
                    databasesLoadedState.value = true
                }
                .onFailure { err ->
                    statusMessageState.value = appString(R.string.ui_library_043, err.message ?: appString(R.string.ui_academic_051))
                }
        }
    }

    fun openDatabase(db: LibraryDatabase) {
        selectedDbState.value = db
        detailLoadState.value = DatabaseDetailLoadState.Loading
        viewModelScope.launch {
            runCatching { repo.loadLibraryDatabaseDetail(db.id) }
                .onSuccess { detail ->
                    if (selectedDbState.value?.id == db.id) {
                        detailLoadState.value = DatabaseDetailLoadState.Loaded(detail)
                    }
                }
                .onFailure { err ->
                    if (selectedDbState.value?.id == db.id) {
                        detailLoadState.value = DatabaseDetailLoadState.Error(
                            err.message ?: appString(R.string.ui_library_044),
                        )
                    }
                }
        }
    }

    fun closeDatabaseDetail() {
        selectedDbState.value = null
    }

    private fun loadSeatRecords() {
        if (loadingMoreSeatRecordsState.value) return
        viewModelScope.launch {
            loadingMoreSeatRecordsState.value = true
            if (seatRecordsState.value !is SeatRecordsLoadState.Loaded) {
                seatRecordsState.value = SeatRecordsLoadState.Loading
            }
            runCatching { repo.loadLibrarySeatRecords(page = 1, pageSize = SEAT_PAGE_SIZE) }
                .onSuccess { records ->
                    seatRecordsState.value = if (records == null) {
                        SeatRecordsLoadState.Error(appString(R.string.ui_library_040))
                    } else {
                        SeatRecordsLoadState.Loaded(records)
                    }
                }
                .onFailure { err ->
                    seatRecordsState.value = SeatRecordsLoadState.Error(
                        err.message ?: appString(R.string.ui_library_041),
                    )
                }
            loadingMoreSeatRecordsState.value = false
        }
    }

    /** 追加下一页历史预约与违约记录；分栏各自判断是否还有下一页。 */
    fun loadMoreSeatRecords() {
        val loaded = seatRecordsState.value as? SeatRecordsLoadState.Loaded ?: return
        if (loadingMoreSeatRecordsState.value) return
        val history = loaded.records.history
        val breach = loaded.records.breach
        val historyHasMore = history != null && history.items.size < history.total
        val breachHasMore = breach != null && breach.items.size < breach.total
        if (!historyHasMore && !breachHasMore) return
        val nextPage = maxOf(history?.page ?: 1, breach?.page ?: 1) + 1

        viewModelScope.launch {
            loadingMoreSeatRecordsState.value = true
            runCatching { repo.loadLibrarySeatRecords(page = nextPage, pageSize = SEAT_PAGE_SIZE) }
                .onSuccess { next ->
                    if (next == null) {
                        statusMessageState.value = appString(R.string.ui_library_040)
                    } else {
                        seatRecordsState.value = SeatRecordsLoadState.Loaded(
                            mergeSeatRecords(loaded.records, next),
                        )
                    }
                }
                .onFailure { err ->
                    statusMessageState.value = appString(R.string.ui_library_045, err.message ?: appString(R.string.ui_academic_051))
                }
            loadingMoreSeatRecordsState.value = false
        }
    }

    private fun mergeSeatRecords(
        old: LibrarySeatRecords,
        next: LibrarySeatRecords,
    ): LibrarySeatRecords {
        val mergedHistory = if (old.history != null && next.history != null) {
            val merged = (old.history.items + next.history.items).distinctBy { seatRecordKey(it) }
            old.history.copy(
                total = maxOf(old.history.total, next.history.total),
                page = next.history.page,
                items = merged,
            )
        } else {
            next.history ?: old.history
        }
        val mergedBreach = if (old.breach != null && next.breach != null) {
            val merged = (old.breach.items + next.breach.items).distinctBy { seatBreachKey(it) }
            old.breach.copy(
                total = maxOf(old.breach.total, next.breach.total),
                page = next.breach.page,
                items = merged,
            )
        } else {
            next.breach ?: old.breach
        }
        return next.copy(
            history = mergedHistory,
            breach = mergedBreach,
            sectionErrors = (old.sectionErrors + next.sectionErrors).distinct(),
        )
    }

    private fun seatRecordKey(record: LibrarySeatRecord): String =
        record.id ?: listOf(record.receipt, record.date, record.timeRange, record.seatLabel)
            .joinToString("|")

    private fun seatBreachKey(record: LibrarySeatBreach): String =
        record.id ?: listOf(record.date, record.timeRange, record.seatLabel, record.reason)
            .joinToString("|")

    private fun loadSpaceRecords() {
        if (spaceRecordsState.value is SpaceRecordsLoadState.Loading) return
        viewModelScope.launch {
            spaceRecordsState.value = SpaceRecordsLoadState.Loading
            runCatching { repo.loadLibrarySpaceRecords(page = 1, pageSize = SPACE_PAGE_SIZE) }
                .onSuccess { records ->
                    spaceRecordsState.value = if (records == null) {
                        SpaceRecordsLoadState.Error(appString(R.string.ui_library_062))
                    } else {
                        SpaceRecordsLoadState.Loaded(records)
                    }
                }
                .onFailure { err ->
                    spaceRecordsState.value = SpaceRecordsLoadState.Error(
                        err.message ?: appString(R.string.ui_library_063),
                    )
                }
        }
    }

    private fun loadSpaceAvailability() {
        if (spaceAvailabilityState.value is SpaceAvailabilityLoadState.Loading) return
        viewModelScope.launch {
            spaceAvailabilityState.value = SpaceAvailabilityLoadState.Loading
            runCatching { repo.loadLibrarySpaceAvailability() }
                .onSuccess { availability ->
                    spaceAvailabilityState.value = if (availability == null) {
                        SpaceAvailabilityLoadState.Error(appString(R.string.ui_library_062))
                    } else {
                        SpaceAvailabilityLoadState.Loaded(availability)
                    }
                }
                .onFailure { err ->
                    spaceAvailabilityState.value = SpaceAvailabilityLoadState.Error(
                        err.message ?: appString(R.string.ui_library_064),
                    )
                }
        }
    }

    fun openUrl(url: String?, context: Context) {
        val clean = url?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (!openExternalUrl(context, clean)) {
            statusMessageState.value = appString(R.string.ui_library_046)
        }
    }

    fun clearStatusMessage() {
        statusMessageState.value = null
    }

    private companion object {
        const val SEAT_PAGE_SIZE = 10
        const val SPACE_PAGE_SIZE = 10
    }
}
