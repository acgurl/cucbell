package com.acgurl.cucbell.parsing

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong

/**
 * 校园卡数据模型与归一化（对齐引擎 normalize/card.js 与 card.js）。
 * 注意：上游原始金额单位全部为「分」，归一化后统一转换为「元」（CNY）。
 */

@Serializable
data class CardStatus(
    val code: String = "",
    val label: String = "未知",
)

@Serializable
data class CardAccount(
    val holderName: String? = null,
    val balance: Double = 0.0,
    val currency: String = "CNY",
    val status: CardStatus = CardStatus(),
    val validUntil: String? = null,
    val hasPhysicalCard: Boolean = false,
    val hasVirtualCard: Boolean = false,
)

enum class CardBillsSource {
    AUTO,
    BILLS,
    TRANSACTIONS,
}

@Serializable
data class CardMonthlyBill(
    val month: String,
    val amount: Double,
    val count: Int? = null,
)

@Serializable
data class CardBills(
    val currency: String = "CNY",
    val source: String = SOURCE_BILLS,
    val months: List<CardMonthlyBill> = emptyList(),
) {
    fun hasNonZeroAmount(): Boolean = months.any { abs(it.amount) >= 0.005 }

    /** 旧缓存或上游接口返回全 0 且尚未经过流水汇总兜底时返回 true。 */
    fun needsTransactionFallback(): Boolean =
        months.isEmpty() || (source != SOURCE_TRANSACTIONS && !hasNonZeroAmount())

    companion object {
        const val SOURCE_BILLS = "bills"
        const val SOURCE_TRANSACTIONS = "transactions"
    }
}

data class CardLedger(
    val bills: CardBills,
    val transactions: List<CardTransaction>,
)

@Serializable
data class CardTransaction(
    val merchant: String? = null,
    val title: String? = null,
    val amount: Double = 0.0,
    val currency: String = "CNY",
    val direction: String = "none",
    val balance: Double? = null,
    val time: String? = null,
    val timestamp: Long? = null,
    val code: String? = null,
)

@Serializable
data class CardTransactionPage(
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 20,
    val totalPages: Int = 0,
    val pageSum: Double = 0.0,
    val currency: String = "CNY",
    val items: List<CardTransaction> = emptyList(),
)

enum class CardTradeType(
    val key: String,
    val defaultCode: String,
    val optionLabel: String?,
    val displayLabel: String,
) {
    ALL("all", "-1", null, "全部"),
    CONSUMPTION("consumption", "1", "消费流水", "消费"),
    RECHARGE("recharge", "2", "充值流水", "充值"),
    SUBSIDY("subsidy", "3", "补助流水", "补助"),
    TRANSFER("transfer", "4", "转账流水", "转账"),
}

object CardNormalizer {

    val STATUS_LABELS: Map<String, String> = mapOf(
        "1" to "正常",
        "2" to "挂失",
        "3" to "冻结",
        "4" to "注销",
        "5" to "预售",
        "6" to "人工冻结",
    )

    private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val MONTH_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM")

    private val SUBSIDY_REGEX = Regex("""补助|补贴|津贴|餐补""")
    private val RECHARGE_REGEX = Regex("""充值|圈存|存款|入账""")
    private val TRANSFER_REGEX = Regex("""转账|转入|转出|划拨""")
    private val CONSUMPTION_REFUND_REGEX = Regex("""冲正|退款|退费|撤销""")
    private val CONSUMPTION_REGEX = Regex("""消费|扣款|扣费|缴费|水控|电控|淋浴|洗衣|饮水""")

    fun fenToYuan(fen: Double?): Double {
        if (fen == null || !fen.isFinite()) return 0.0
        return fen.roundToLong() / 100.0
    }

    fun fenSumToYuan(values: Iterable<Double?>): Double {
        var total = 0.0
        for (value in values) {
            if (value != null && value.isFinite()) {
                total += value
            }
        }
        return total.roundToLong() / 100.0
    }

    fun formatYuan(amount: Double): String = "%.2f".format(amount)

    fun lastMonths(count: Int, now: YearMonth = YearMonth.now()): List<String> {
        if (count <= 0) return emptyList()
        val start = now.minusMonths((count - 1).toLong())
        return (0 until count).map { offset ->
            start.plusMonths(offset.toLong()).format(MONTH_FORMATTER)
        }
    }

    fun normalizeAccount(resultData: JsonObject?): CardAccount {
        val data = resultData ?: JsonObject(emptyMap())
        val account = data["accountinfo"] as? JsonObject ?: JsonObject(emptyMap())
        val user = account["cardUserinfo"] as? JsonObject ?: JsonObject(emptyMap())
        val cards = data["cardinfos"] as? JsonArray ?: JsonArray(emptyList())
        val firstCard = cards.firstOrNull() as? JsonObject
        val qr = data["qrcodeinfo"] as? JsonObject

        val statusCode = account["accstatus"].asStringOrNull()?.trim().orEmpty()
        val validUntilRaw = firstCard?.get("effectdate").asStringOrNull()
            ?: qr?.get("effectdate").asStringOrNull()

        return CardAccount(
            holderName = user["username"].asTrimmedOrNull(),
            balance = fenToYuan(account["balance"].asDoubleOrNull()),
            currency = "CNY",
            status = CardStatus(
                code = statusCode,
                label = STATUS_LABELS[statusCode] ?: "未知",
            ),
            validUntil = validUntilRaw?.trim()?.split(' ')?.firstOrNull()?.takeIf { it.isNotEmpty() },
            hasPhysicalCard = cards.isNotEmpty(),
            hasVirtualCard = qr != null,
        )
    }

    fun normalizeBills(resultData: JsonElement?, months: List<String>): CardBills {
        val values = resultData as? JsonArray ?: JsonArray(emptyList())
        val items = months.mapIndexed { index, month ->
            val rawFen = values.getOrNull(index).asDoubleOrNull() ?: 0.0
            CardMonthlyBill(month = month, amount = fenToYuan(rawFen))
        }
        return CardBills(
            currency = "CNY",
            source = CardBills.SOURCE_BILLS,
            months = items,
        )
    }

    /**
     * 按流水摘要与金额方向推断交易类型，用于本地全量流水筛选与月度消费汇总。
     */
    fun classifyTradeType(tx: CardTransaction): CardTradeType {
        val label = listOfNotNull(tx.title, tx.merchant).joinToString(" ")
        return when {
            SUBSIDY_REGEX.containsMatchIn(label) -> CardTradeType.SUBSIDY
            RECHARGE_REGEX.containsMatchIn(label) -> CardTradeType.RECHARGE
            TRANSFER_REGEX.containsMatchIn(label) -> CardTradeType.TRANSFER
            CONSUMPTION_REFUND_REGEX.containsMatchIn(label) -> CardTradeType.CONSUMPTION
            CONSUMPTION_REGEX.containsMatchIn(label) -> CardTradeType.CONSUMPTION
            tx.amount < 0.0 -> CardTradeType.CONSUMPTION
            tx.amount > 0.0 -> CardTradeType.RECHARGE
            else -> CardTradeType.CONSUMPTION
        }
    }

    /**
     * 按消费流水反推各月净消费额与消费笔数（仅计入消费及消费退款/冲正，不混入充值/补助/转账）。
     */
    fun aggregateMonthlyConsumption(
        months: List<String>,
        transactions: List<CardTransaction>,
    ): CardBills {
        class Bucket(var netFen: Long = 0L, var count: Int = 0)

        val buckets = LinkedHashMap<String, Bucket>(months.size)
        for (month in months) {
            buckets[month] = Bucket()
        }
        for (tx in transactions) {
            if (classifyTradeType(tx) != CardTradeType.CONSUMPTION) continue
            val month = tx.time?.takeIf { it.length >= 7 }?.substring(0, 7) ?: continue
            val bucket = buckets[month] ?: continue
            bucket.netFen += (tx.amount * 100.0).roundToLong()
            bucket.count += 1
        }
        val items = months.map { month ->
            val bucket = buckets.getValue(month)
            val spendingFen = (-bucket.netFen).coerceAtLeast(0L)
            CardMonthlyBill(
                month = month,
                amount = spendingFen / 100.0,
                count = bucket.count,
            )
        }
        return CardBills(
            currency = "CNY",
            source = CardBills.SOURCE_TRANSACTIONS,
            months = items,
        )
    }

    fun sortTransactionsNewestFirst(transactions: List<CardTransaction>): List<CardTransaction> =
        transactions.sortedWith(
            compareByDescending<CardTransaction> { it.time.orEmpty() }
                .thenByDescending { it.timestamp ?: Long.MIN_VALUE },
        )

    fun filterTransactions(
        transactions: List<CardTransaction>,
        from: String,
        to: String,
        type: CardTradeType,
    ): List<CardTransaction> = transactions.filter { tx ->
        val date = tx.time?.takeIf { it.length >= 10 }?.substring(0, 10) ?: return@filter false
        if (date !in from..to) return@filter false
        type == CardTradeType.ALL || classifyTradeType(tx) == type
    }

    fun normalizeTransaction(row: JsonObject): CardTransaction {
        val amount = fenToYuan(row["txamt"].asDoubleOrNull())
        val timestamp = row["txdate"].asLongOrNull()
        val balanceElem = row["balance"]
        val balanceYuan = if (balanceElem == null || balanceElem is JsonNull) {
            null
        } else {
            balanceElem.asDoubleOrNull()?.let { fenToYuan(it) }
        }
        val direction = when {
            amount < 0.0 -> "out"
            amount > 0.0 -> "in"
            else -> "none"
        }
        return CardTransaction(
            merchant = row["mername"].asTrimmedOrNull(),
            title = row["txname"].asTrimmedOrNull(),
            amount = amount,
            currency = "CNY",
            direction = direction,
            balance = balanceYuan,
            time = formatCardTimestamp(row["txdate"]),
            timestamp = timestamp,
            code = row["txcode"].asTrimmedOrNull(),
        )
    }

    fun normalizeTransactionPage(
        resultData: JsonObject?,
        page: Int,
        pageSize: Int,
    ): CardTransactionPage {
        val data = resultData ?: JsonObject(emptyMap())
        val rows = (data["rows"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val total = data["total"].asIntOrNull() ?: 0
        val items = rows.map(::normalizeTransaction)
        val rawAmounts = rows.map { it["txamt"].asDoubleOrNull() }
        val safePageSize = pageSize.coerceAtLeast(1)
        val totalPages = if (total > 0) ceil(total.toDouble() / safePageSize).toInt() else 0

        return CardTransactionPage(
            total = total,
            page = page,
            pageSize = safePageSize,
            totalPages = totalPages,
            pageSum = fenSumToYuan(rawAmounts),
            currency = "CNY",
            items = items,
        )
    }

    internal fun formatCardTimestamp(
        element: JsonElement?,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String? {
        if (element == null || element is JsonNull) return null
        val rawStr = (element as? JsonPrimitive)?.contentOrNull?.trim()
        if (rawStr != null && Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$""").matches(rawStr)) {
            return rawStr
        }
        val ts = element.asLongOrNull()
        if (ts != null) {
            return runCatching {
                Instant.ofEpochMilli(ts).atZone(zoneId).toLocalDateTime().format(TIME_FORMATTER)
            }.getOrNull()
        }
        if (rawStr != null) {
            return runCatching {
                Instant.parse(rawStr).atZone(zoneId).toLocalDateTime().format(TIME_FORMATTER)
            }.getOrNull()
        }
        return null
    }
}

private fun JsonElement?.asStringOrNull(): String? {
    val prim = this as? JsonPrimitive ?: return null
    return prim.contentOrNull
}

private fun JsonElement?.asTrimmedOrNull(): String? =
    asStringOrNull()?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonElement?.asDoubleOrNull(): Double? {
    val prim = this as? JsonPrimitive ?: return null
    return prim.doubleOrNull ?: prim.contentOrNull?.trim()?.toDoubleOrNull()
}

private fun JsonElement?.asLongOrNull(): Long? {
    val prim = this as? JsonPrimitive ?: return null
    return prim.longOrNull
        ?: prim.contentOrNull?.trim()?.toLongOrNull()
        ?: prim.doubleOrNull?.takeIf { it.isFinite() }?.toLong()
}

private fun JsonElement?.asIntOrNull(): Int? =
    asLongOrNull()?.toInt()
