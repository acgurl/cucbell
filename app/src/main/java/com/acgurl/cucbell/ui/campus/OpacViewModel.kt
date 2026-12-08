package com.acgurl.cucbell.ui.campus

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.R
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.OpacBookDetail
import com.acgurl.cucbell.parsing.OpacBorrowPage
import com.acgurl.cucbell.parsing.OpacSearchResult
import com.acgurl.cucbell.ui.appString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class OpacSearchType(val solrType: String) {
    ALL("TEXTALL"),
    TITLE("TITLE"),
    AUTHOR("AUTHOR"),
    ISBN("ISN_SHOW"),
}

/**
 * 图书馆馆藏检索 ViewModel（OPAC 只读）。
 *
 * 首次检索会命中汇文 WAF 人机检测：前台弹出 WebView 自动完成挑战并导入 Cookie，
 * 之后检索、详情与「我的借阅」都走原生请求。
 */
class OpacViewModel(application: Application) : AndroidViewModel(application) {

    data class OpacUiState(
        val query: String = "",
        val searchType: OpacSearchType = OpacSearchType.ALL,
        val searching: Boolean = false,
        val result: OpacSearchResult? = null,
        val loadingMore: Boolean = false,
        val detailRecCtrlId: String? = null,
        val detailTitle: String? = null,
        val detailLoading: Boolean = false,
        val detail: OpacBookDetail? = null,
        val detailError: String? = null,
        val borrowLoading: Boolean = false,
        val borrowLoaded: Boolean = false,
        val borrow: OpacBorrowPage? = null,
        val borrowError: String? = null,
        val historyLoading: Boolean = false,
        val historyLoaded: Boolean = false,
        val history: OpacBorrowPage? = null,
        val historyError: String? = null,
        val verificationRequired: Boolean = false,
        val verificationMessage: String? = null,
        val statusMessage: String? = null,
    )

    private sealed interface Pending {
        data class Search(
            val keyword: String,
            val type: OpacSearchType,
            val page: Int,
            val append: Boolean,
        ) : Pending

        data class Detail(val recCtrlId: String, val title: String?) : Pending

        data object Borrow : Pending

        data object History : Pending
    }

    private val client = AppGraph.opacClient
    private val _uiState = MutableStateFlow(OpacUiState())
    val uiState = _uiState.asStateFlow()

    private var pending: Pending? = null

    fun updateQuery(value: String) {
        _uiState.update { it.copy(query = value) }
    }

    fun selectSearchType(type: OpacSearchType) {
        _uiState.update { it.copy(searchType = type) }
    }

    fun submitSearch() {
        val state = _uiState.value
        val keyword = state.query.trim()
        if (keyword.isEmpty()) {
            _uiState.update { it.copy(statusMessage = appString(R.string.ui_opac_011)) }
            return
        }
        performSearch(
            Pending.Search(
                keyword = keyword,
                type = state.searchType,
                page = 1,
                append = false,
            ),
        )
    }

    fun loadMore() {
        val state = _uiState.value
        val result = state.result ?: return
        if (state.loadingMore || state.searching) return
        if (result.page >= result.totalPages) return
        val type = OpacSearchType.entries.firstOrNull { it.solrType == result.solrType }
            ?: state.searchType
        performSearch(
            Pending.Search(
                keyword = result.keyword,
                type = type,
                page = result.page + 1,
                append = true,
            ),
        )
    }

    fun openDetail(recCtrlId: String, title: String?) {
        performDetail(Pending.Detail(recCtrlId, title))
    }

    fun closeDetail() {
        _uiState.update {
            it.copy(
                detailRecCtrlId = null,
                detailTitle = null,
                detailLoading = false,
                detail = null,
                detailError = null,
            )
        }
    }

    fun loadBorrow() {
        if (_uiState.value.borrowLoading) return
        pending = Pending.Borrow
        _uiState.update { it.copy(borrowLoading = true, borrowError = null) }
        viewModelScope.launch {
            try {
                val page = client.borrowInfo()
                pending = null
                _uiState.update {
                    it.copy(
                        borrowLoading = false,
                        borrowLoaded = true,
                        borrow = page,
                        borrowError = null,
                    )
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _uiState.update { it.copy(borrowLoading = false) }
                if (error is UpstreamException.OpacVerificationRequired) {
                    pending = Pending.Borrow
                    askForVerification(error)
                } else {
                    pending = null
                    _uiState.update {
                        it.copy(
                            borrowLoaded = true,
                            borrowError = errorMessage(error, R.string.ui_opac_033),
                        )
                    }
                }
            }
        }
    }

    fun loadHistory() {
        if (_uiState.value.historyLoading) return
        pending = Pending.History
        _uiState.update { it.copy(historyLoading = true, historyError = null) }
        viewModelScope.launch {
            try {
                val page = client.borrowHistory()
                pending = null
                _uiState.update {
                    it.copy(
                        historyLoading = false,
                        historyLoaded = true,
                        history = page,
                        historyError = null,
                    )
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _uiState.update { it.copy(historyLoading = false) }
                if (error is UpstreamException.OpacVerificationRequired) {
                    pending = Pending.History
                    askForVerification(error)
                } else {
                    pending = null
                    _uiState.update {
                        it.copy(
                            historyLoaded = true,
                            historyError = errorMessage(error, R.string.ui_opac_033),
                        )
                    }
                }
            }
        }
    }

    fun onVerified() {
        val action = pending
        pending = null
        client.clearSessionCache()
        _uiState.update { it.copy(verificationRequired = false, verificationMessage = null) }
        when (action) {
            is Pending.Search -> performSearch(action)
            is Pending.Detail -> performDetail(action)
            is Pending.Borrow -> loadBorrow()
            is Pending.History -> loadHistory()
            null -> Unit
        }
    }

    fun cancelVerification() {
        pending = null
        _uiState.update { it.copy(verificationRequired = false, verificationMessage = null) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun performSearch(action: Pending.Search) {
        pending = action
        _uiState.update {
            it.copy(
                searching = !action.append,
                loadingMore = action.append,
                result = if (action.append) it.result else null,
                statusMessage = null,
            )
        }
        viewModelScope.launch {
            try {
                val page = client.search(
                    keyword = action.keyword,
                    solrType = action.type.solrType,
                    pageNo = action.page,
                )
                pending = null
                _uiState.update { state ->
                    val items = if (action.append && state.result != null) {
                        (state.result.items + page.items).distinctBy { it.recCtrlId }
                    } else {
                        page.items
                    }
                    state.copy(
                        searching = false,
                        loadingMore = false,
                        result = page.copy(items = items),
                    )
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _uiState.update { it.copy(searching = false, loadingMore = false) }
                if (error is UpstreamException.OpacVerificationRequired) {
                    pending = action
                    askForVerification(error)
                } else {
                    pending = null
                    _uiState.update {
                        it.copy(statusMessage = errorMessage(error, R.string.ui_opac_032))
                    }
                }
            }
        }
    }

    private fun performDetail(action: Pending.Detail) {
        pending = action
        _uiState.update {
            it.copy(
                detailRecCtrlId = action.recCtrlId,
                detailTitle = action.title,
                detailLoading = true,
                detail = null,
                detailError = null,
            )
        }
        viewModelScope.launch {
            try {
                val detail = client.detail(action.recCtrlId, action.title)
                pending = null
                _uiState.update {
                    it.copy(detailLoading = false, detail = detail, detailError = null)
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                _uiState.update { it.copy(detailLoading = false) }
                if (error is UpstreamException.OpacVerificationRequired) {
                    pending = action
                    askForVerification(error)
                } else {
                    pending = null
                    _uiState.update {
                        it.copy(detailError = errorMessage(error, R.string.ui_opac_034))
                    }
                }
            }
        }
    }

    private fun askForVerification(error: Throwable) {
        _uiState.update {
            it.copy(
                searching = false,
                loadingMore = false,
                verificationRequired = true,
                verificationMessage = error.message ?: appString(R.string.ui_opac_027),
            )
        }
    }

    private fun errorMessage(error: Throwable, fallback: Int): String {
        val message = error.message?.takeIf { it.isNotBlank() } ?: appString(R.string.ui_opac_042)
        return appString(fallback, message)
    }
}