package com.acgurl.cucbell.ui.campus

import com.acgurl.cucbell.sync.*

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.R
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.CardAccount
import com.acgurl.cucbell.parsing.CardBills
import com.acgurl.cucbell.parsing.CardNormalizer
import com.acgurl.cucbell.parsing.CardTradeType
import com.acgurl.cucbell.parsing.CardTransaction
import com.acgurl.cucbell.util.Dates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.ceil
import com.acgurl.cucbell.ui.appString

enum class CardDateRange(@StringRes val labelRes: Int) {
    LAST_7_DAYS(R.string.card_range_7_days),
    LAST_30_DAYS(R.string.card_range_30_days),
    THIS_MONTH(R.string.card_range_this_month),
    LAST_6_MONTHS(R.string.card_range_6_months),
}

/**
 * 校园卡详情页 ViewModel：余额、近 6 个月消费趋势与交易流水本地筛选分页（复用全量账单流水）。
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
    private val visibleLimitState = MutableStateFlow(PAGE_SIZE)
    private val refreshingState = MutableStateFlow(false)
    private val errorState = MutableStateFlow<Pair<String?, Boolean>>(null to false)

    val uiState: StateFlow<CardUiState> = combine(
        repo.snapshot,
        filterState,
        visibleLimitState,
        refreshingState,
        errorState,
    ) { snap, (tradeType, dateRange), visibleLimit, refreshing, (errMsg, errRenew) ->
        val (from, to) = resolveDateBounds(dateRange)
        val filtered = CardNormalizer.filterTransactions(
            transactions = snap.cardTransactions,
            from = from,
            to = to,
            type = tradeType,
        )
        val visible = filtered.take(visibleLimit)
        val total = filtered.size
        val totalPages = if (total > 0) ceil(total.toDouble() / PAGE_SIZE).toInt() else 0
        val page = if (total > 0) ceil(visible.size.toDouble() / PAGE_SIZE).toInt() else 1
        CardUiState(
            account = snap.cardAccount,
            bills = snap.cardBills,
            updatedAt = snap.cardUpdatedAt,
            selectedType = tradeType,
            selectedRange = dateRange,
            transactions = visible,
            page = page,
            totalPages = totalPages,
            total = total,
            refreshing = refreshing,
            loadingTx = refreshing && snap.cardTransactions.isEmpty(),
            loadingMore = false,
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
            val snap = repo.snapshot.value
            val needRefresh = snap.cardAccount == null ||
                snap.cardBills == null ||
                snap.needsCardLedgerBackfill()
            if (needRefresh) {
                refreshAll(forceAccount = true)
            }
        }
    }

    fun refreshAll(forceAccount: Boolean = true) {
        if (refreshingState.value) return
        viewModelScope.launch {
            refreshingState.value = true
            errorState.value = null to false
            if (forceAccount) {
                runCatching { repo.refreshCard(includeBills = true) }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        errorState.value = (err.message ?: appString(R.string.ui_card_021)) to (err is UpstreamException.SessionExpired)
                    }
            }
            visibleLimitState.value = PAGE_SIZE
            refreshingState.value = false
        }
    }

    fun selectTradeType(type: CardTradeType) {
        if (filterState.value.first == type) return
        filterState.value = type to filterState.value.second
        visibleLimitState.value = PAGE_SIZE
    }

    fun selectDateRange(range: CardDateRange) {
        if (filterState.value.second == range) return
        filterState.value = filterState.value.first to range
        visibleLimitState.value = PAGE_SIZE
    }

    fun loadMore() {
        val current = uiState.value
        if (current.transactions.size >= current.total) return
        visibleLimitState.value += PAGE_SIZE
    }

    fun clearError() {
        errorState.value = null to false
    }

    private fun resolveDateBounds(range: CardDateRange): Pair<String, String> {
        val today = LocalDate.now()
        val from = when (range) {
            CardDateRange.LAST_7_DAYS -> today.minusDays(6)
            CardDateRange.LAST_30_DAYS -> today.minusDays(29)
            CardDateRange.THIS_MONTH -> today.withDayOfMonth(1)
            CardDateRange.LAST_6_MONTHS -> YearMonth.from(today).minusMonths(5).atDay(1)
        }
        val to = when (range) {
            CardDateRange.LAST_6_MONTHS -> YearMonth.from(today).atEndOfMonth()
            else -> today
        }
        return Dates.format(from) to Dates.format(to)
    }

    companion object {
        private const val PAGE_SIZE = 20
    }
}
