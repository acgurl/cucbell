package com.acgurl.cucbell.ui.campus

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.parsing.LibraryDatabase
import com.acgurl.cucbell.parsing.LibraryDatabaseDetail
import com.acgurl.cucbell.parsing.LibraryNewsItem
import com.acgurl.cucbell.parsing.LibraryOverview
import com.acgurl.cucbell.ui.todos.openExternalUrl
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibraryTab {
    NEWS,
    DATABASES,
}

sealed interface DatabaseDetailLoadState {
    data object Loading : DatabaseDetailLoadState
    data class Loaded(val detail: LibraryDatabaseDetail) : DatabaseDetailLoadState
    data class Error(val message: String) : DatabaseDetailLoadState
}

/**
 * 智慧图书馆 ViewModel（实时在馆人数/空座/室温 + 馆内资讯 + 数据库导航）。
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

    val uiState: StateFlow<LibraryUiState> = combine(
        repo.snapshot,
        activeTabState,
        refreshingState,
        newsFlow,
        combine(dbFlow, statusMessageState) { d, msg -> d to msg },
    ) { snap, tab, refreshing, news, (db, statusMsg) ->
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
            activeTab = tab,
            overview = snap.libraryOverview,
            updatedAt = snap.libraryUpdatedAt,
            refreshing = refreshing,
            newsItems = news.items,
            newsPage = news.page,
            newsTotalPages = news.totalPages,
            loadingMoreNews = news.loadingMore,
            databases = db.databases,
            databasesLoaded = db.loaded,
            dbSearchQuery = db.query,
            filteredDatabases = filtered,
            selectedDatabase = db.selected,
            detailLoadState = db.detailState,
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

                overviewJob.await().onFailure { errs.add("实时状态：${it.message ?: "失败"}") }
                newsJob.await()
                    .onSuccess { page ->
                        newsItemsState.value = page.items
                        newsPageState.value = page.page
                        newsTotalPagesState.value = page.totalPages
                    }
                    .onFailure { errs.add("资讯：${it.message ?: "失败"}") }
                dbJob?.await()
                    ?.onSuccess { list ->
                        databasesState.value = list
                        databasesLoadedState.value = true
                    }
                    ?.onFailure { errs.add("数据库：${it.message ?: "失败"}") }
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
                    statusMessageState.value = "加载更多资讯失败：${err.message ?: "未知错误"}"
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
                    statusMessageState.value = "加载数据库导航失败：${err.message ?: "未知错误"}"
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
                            err.message ?: "加载数据库详情失败",
                        )
                    }
                }
        }
    }

    fun closeDatabaseDetail() {
        selectedDbState.value = null
    }

    fun openUrl(url: String?, context: Context) {
        val clean = url?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (!openExternalUrl(context, clean)) {
            statusMessageState.value = "未找到可用的浏览器打开链接"
        }
    }

    fun clearStatusMessage() {
        statusMessageState.value = null
    }
}
