package com.acgurl.cucbell.ui.campus

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.CardAccount
import com.acgurl.cucbell.parsing.CardBills
import com.acgurl.cucbell.parsing.CardTradeType
import com.acgurl.cucbell.parsing.CardTransaction
import com.acgurl.cucbell.util.Dates
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class CardDateRange(val label: String) {
    LAST_7_DAYS("近 7 天"),
    LAST_30_DAYS("近 30 天"),
    THIS_MONTH("本月"),
}

/**
 * 校园卡详情页 ViewModel：余额、近 6 个月消费趋势与交易流水分页查询。
 */
class CardViewModel(application: Application) : AndroidViewModel(application) {

    data class CardUiState(
        val account: CardAccount? = null,
        val bills: CardBills? = null,
        val updatedAt: Long? = null,
        val selectedType: CardTradeType = CardTradeType.ALL,
        val selectedRange: CardDateRange = CardDateRange.LAST_7_DAYS,
        val transactions: List<CardTransaction> = emptyList(),
        val page: Int = 1,
        val totalPages: Int = 0,
        val total: Int = 0,
        val refreshing: Boolean = false,
        val loadingTx: Boolean = false,
        val loadingMore: Boolean = false,
        val errorMessage: String? = null,
        val casNeedsRenew: Boolean = false,
    )

    private val repo = AppGraph.campusRepository

    private val filterState = MutableStateFlow(CardTradeType.ALL to CardDateRange.LAST_7_DAYS)
    private val txListState = MutableStateFlow(TxListSnapshot())
    private val loadingFlagsState = MutableStateFlow(LoadingFlags())
    private val errorState = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private var txJob: Job? = null

    private data class TxListSnapshot(
        val items: List<CardTransaction> = emptyList(),
        val page: Int = 1,
        val totalPages: Int = 0,
        val total: Int = 0,
    )

    private data class LoadingFlags(
        val refreshing: Boolean = false,
        val loadingTx: Boolean = false,
        val loadingMore: Boolean = false,
    )

    val uiState: StateFlow<CardUiState> = combine(
        repo.snapshot,
        filterState,
        txListState,
        loadingFlagsState,
        errorState,
    ) { snap, (tradeType, dateRange), txSnap, flags, (errMsg, errRenew) ->
        CardUiState(
            account = snap.cardAccount,
            bills = snap.cardBills,
            updatedAt = snap.cardUpdatedAt,
            selectedType = tradeType,
            selectedRange = dateRange,
            transactions = txSnap.items,
            page = txSnap.page,
            totalPages = txSnap.totalPages,
            total = txSnap.total,
            refreshing = flags.refreshing,
            loadingTx = flags.loadingTx,
            loadingMore = flags.loadingMore,
            errorMessage = errMsg,
            casNeedsRenew = errRenew || snap.casNeedsRenew,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CardUiState(),
    )

    init {
        viewModelScope.launch {
            repo.ensureLoaded()
            refreshAll(forceAccount = repo.snapshot.value.cardAccount == null)
        }
    }

    fun refreshAll(forceAccount: Boolean = true) {
        viewModelScope.launch {
            loadingFlagsState.value = loadingFlagsState.value.copy(refreshing = true)
            errorState.value = null to false
            if (forceAccount) {
                runCatching { repo.refreshCard(includeBills = true) }
                    .onFailure { err ->
                        errorState.value = (err.message ?: "校园卡刷新失败") to (err is UpstreamException.SessionExpired)
                    }
            }
            loadTransactionsPage(page = 1, append = false)
            loadingFlagsState.value = loadingFlagsState.value.copy(refreshing = false)
        }
    }

    fun selectTradeType(type: CardTradeType) {
        if (filterState.value.first == type) return
        filterState.value = type to filterState.value.second
        loadTransactionsPage(page = 1, append = false)
    }

    fun selectDateRange(range: CardDateRange) {
        if (filterState.value.second == range) return
        filterState.value = filterState.value.first to range
        loadTransactionsPage(page = 1, append = false)
    }

    fun loadMore() {
        val current = txListState.value
        val flags = loadingFlagsState.value
        if (flags.loadingTx || flags.loadingMore || current.page >= current.totalPages) return
        loadTransactionsPage(page = current.page + 1, append = true)
    }

    fun clearError() {
        errorState.value = null to false
    }

    private fun loadTransactionsPage(page: Int, append: Boolean) {
        txJob?.cancel()
        txJob = viewModelScope.launch {
            if (append) {
                loadingFlagsState.value = loadingFlagsState.value.copy(loadingMore = true)
            } else {
                loadingFlagsState.value = loadingFlagsState.value.copy(loadingTx = true)
                errorState.value = null to false
            }

            val (tradeType, dateRange) = filterState.value
            val (from, to) = resolveDateBounds(dateRange)

            runCatching {
                repo.loadCardTransactions(
                    from = from,
                    to = to,
                    type = tradeType,
                    page = page,
                    pageSize = 20,
                )
            }.onSuccess { result ->
                val merged = if (append) {
                    txListState.value.items + result.items
                } else {
                    result.items
                }
                txListState.value = TxListSnapshot(
                    items = merged,
                    page = result.page,
                    totalPages = result.totalPages,
                    total = result.total,
                )
            }.onFailure { err ->
                errorState.value = (err.message ?: "流水加载失败") to (err is UpstreamException.SessionExpired)
            }

            loadingFlagsState.value = loadingFlagsState.value.copy(
                loadingTx = false,
                loadingMore = false,
            )
        }
    }

    private fun resolveDateBounds(range: CardDateRange): Pair<String, String> {
        val today = LocalDate.now()
        val from = when (range) {
            CardDateRange.LAST_7_DAYS -> today.minusDays(6)
            CardDateRange.LAST_30_DAYS -> today.minusDays(29)
            CardDateRange.THIS_MONTH -> today.withDayOfMonth(1)
        }
        return Dates.format(from) to Dates.format(today)
    }
}
