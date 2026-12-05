package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.CardAccount
import com.acgurl.cucbell.parsing.CardBills
import com.acgurl.cucbell.parsing.CardNormalizer
import com.acgurl.cucbell.parsing.CardTradeType
import com.acgurl.cucbell.parsing.CardTransaction
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellHeroSurface
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.BellSkeleton
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.util.Dates
import kotlin.math.abs

/**
 * 校园卡详情页：
 * Hero 余额卡 → 近 6 月消费柱状趋势 → 交易流水筛选与分页列表。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardScreen(
    onBack: () -> Unit,
    onOpenCampusQr: () -> Unit = {},
    onNeedsRenew: () -> Unit,
    viewModel: CardViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.campus_card_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        state.updatedAt?.let { ts ->
                            Text(
                                text = "更新于 ${Dates.formatLocalDateTime(ts)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenCampusQr) {
                        Icon(
                            imageVector = Icons.Default.QrCode2,
                            contentDescription = stringResource(R.string.campus_qr_open),
                        )
                    }
                    BellRefreshAction(
                        refreshing = state.refreshing,
                        contentDescription = "刷新校园卡",
                        onClick = { viewModel.refreshAll(forceAccount = true) },
                    )
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { viewModel.refreshAll(forceAccount = true) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (state.casNeedsRenew) {
                    item(key = "card_renew_banner") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(imageVector = Icons.Default.Warning, contentDescription = null)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.home_renew_banner),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onNeedsRenew) {
                                    Text(stringResource(R.string.home_renew_action))
                                }
                            }
                        }
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    item(key = "card_error") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = viewModel::clearError) {
                                    Text("知道了")
                                }
                            }
                        }
                    }
                }

                item(key = "card_hero") {
                    CardHeroSection(account = state.account)
                }

                val bills = state.bills?.takeIf { it.months.isNotEmpty() }
                if (bills != null) {
                    item(key = "card_monthly_bills") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            BellSectionHeader(
                                title = "近 6 个月消费趋势",
                                accentColor = MaterialTheme.colorScheme.primary,
                            )
                            CardMonthlyBillsChart(bills = bills)
                        }
                    }
                } else if (state.refreshing) {
                    item(key = "card_monthly_bills_loading") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            BellSectionHeader(
                                title = "近 6 个月消费趋势",
                                accentColor = MaterialTheme.colorScheme.primary,
                            )
                            BellCard {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 20.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = "正在拉取近 6 个月完整账单…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "card_tx_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BellSectionHeader(
                            title = "交易流水",
                            count = state.total.takeIf { it > 0 },
                            accentColor = MaterialTheme.colorScheme.secondary,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(CardTradeType.entries, key = { it.key }) { type ->
                                FilterChip(
                                    selected = state.selectedType == type,
                                    onClick = { viewModel.selectTradeType(type) },
                                    label = { Text(type.displayLabel) },
                                )
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(CardDateRange.entries, key = { it.name }) { range ->
                                FilterChip(
                                    selected = state.selectedRange == range,
                                    onClick = { viewModel.selectDateRange(range) },
                                    label = { Text(range.label) },
                                )
                            }
                        }
                    }
                }

                if (state.loadingTx && state.transactions.isEmpty()) {
                    item(key = "card_tx_loading") {
                        // 首次拉流水用骨架屏占位，卡片结构先到位，数字后填
                        BellCard {
                            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                repeat(4) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            BellSkeleton(
                                                modifier = Modifier
                                                    .fillMaxWidth(0.62f)
                                                    .height(14.dp),
                                            )
                                            BellSkeleton(
                                                modifier = Modifier
                                                    .fillMaxWidth(0.42f)
                                                    .height(11.dp),
                                            )
                                        }
                                        BellSkeleton(
                                            modifier = Modifier
                                                .width(64.dp)
                                                .height(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (state.transactions.isEmpty()) {
                    item(key = "card_tx_empty") {
                        BellCard {
                            BellEmptyState(
                                icon = Icons.AutoMirrored.Filled.ReceiptLong,
                                title = "该条件下暂无交易记录",
                                subtitle = "可切换上方交易类型或时间范围重试",
                            )
                        }
                    }
                } else {
                    item(key = "card_tx_list") {
                        BellCard {
                            Column {
                                state.transactions.forEachIndexed { index, tx ->
                                    TransactionRow(tx = tx)
                                    if (index < state.transactions.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            thickness = 0.5.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.page < state.totalPages) {
                        item(key = "card_tx_more") {
                            OutlinedButton(
                                onClick = viewModel::loadMore,
                                enabled = !state.loadingMore,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                            ) {
                                if (state.loadingMore) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text("加载更多（${state.transactions.size}/${state.total}）")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardHeroSection(account: CardAccount?) {
    BellHeroSurface {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.CreditCard,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "当前校园卡余额",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                BellPill(
                    text = account?.status?.label ?: "未获取",
                    containerColor = if (account?.status?.code == "1") {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                    },
                    contentColor = if (account?.status?.code == "1") {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                )
            }

            Text(
                text = account?.let { "¥ ${CardNormalizer.formatYuan(it.balance)}" } ?: "¥ --.--",
                style = MaterialTheme.typography.headlineMedium.tabular().copy(
                    fontSize = 34.sp,
                    lineHeight = 40.sp,
                ),
                fontWeight = FontWeight.Bold,
            )

            if (account != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    account.holderName?.let {
                        BellPill(
                            text = it,
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    if (account.hasPhysicalCard) {
                        BellPill(
                            text = "实体卡",
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    if (account.hasVirtualCard) {
                        BellPill(
                            text = "虚拟码",
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    account.validUntil?.let {
                        BellPill(
                            text = "有效期至 $it",
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CardMonthlyBillsChart(bills: CardBills) {
    val maxAmount = bills.months.maxOfOrNull { abs(it.amount) }?.coerceAtLeast(1.0) ?: 1.0
    val totalAmount = bills.months.sumOf { abs(it.amount) }
    val totalCount = bills.months.sumOf { it.count ?: 0 }
    val sourceLabel = when {
        bills.source == CardBills.SOURCE_TRANSACTIONS && totalCount > 0 ->
            "按消费流水汇总 · 共 $totalCount 笔"
        bills.source == CardBills.SOURCE_TRANSACTIONS ->
            "按消费流水汇总"
        else ->
            "月度账单统计"
    }
    BellCard {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                bills.months.forEachIndexed { index, item ->
                    val absAmount = abs(item.amount)
                    val ratio = (absAmount / maxAmount).toFloat().coerceIn(0.04f, 1f)
                    val isLatest = index == bills.months.lastIndex
                    val shortMonth = item.month.substringAfterLast('-').trimStart('0').ifEmpty { item.month } + "月"
                    val amountLabel = when {
                        absAmount < 0.005 -> "0"
                        absAmount < 10.0 -> "%.1f".format(absAmount)
                        else -> "%.0f".format(absAmount)
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = amountLabel,
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = if (isLatest) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(72.dp),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            // 柱子从底部长出来，逐月错峰
                            Box(
                                modifier = Modifier
                                    .width(22.dp)
                                    .height((72f * ratio).dp.coerceAtLeast(6.dp))
                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                    .background(
                                        if (isLatest) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.primaryContainer
                                        },
                                    )
                                    .bellEntrance(
                                        index = index,
                                        key = "card_bar_${item.month}",
                                        offsetY = 16.dp,
                                        durationMillis = 520,
                                    ),
                            )
                        }
                        Text(
                            text = shortMonth,
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            fontWeight = if (isLatest) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isLatest) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 14.dp),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "合计 ¥${CardNormalizer.formatYuan(totalAmount)}",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun TransactionRow(tx: CardTransaction) {
    val isIn = tx.direction == "in"
    val signPrefix = if (isIn && tx.amount > 0) "+" else ""
    val amountText = "$signPrefix${CardNormalizer.formatYuan(tx.amount)}"
    val amountColor = when (tx.direction) {
        "in" -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = tx.merchant?.takeIf { it.isNotBlank() } ?: tx.title ?: "校园卡交易",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = listOfNotNull(
                tx.title?.takeIf { it.isNotBlank() && it != tx.merchant },
                tx.time?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = amountText,
                style = MaterialTheme.typography.titleSmall.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = amountColor,
            )
            tx.balance?.let { bal ->
                Text(
                    text = "余额 ¥${CardNormalizer.formatYuan(bal)}",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
