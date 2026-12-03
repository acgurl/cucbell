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

@Serializable
data class CardMonthlyBill(
    val month: String,
    val amount: Double,
)

@Serializable
data class CardBills(
    val currency: String = "CNY",
    val months: List<CardMonthlyBill> = emptyList(),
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
        return CardBills(currency = "CNY", months = items)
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
