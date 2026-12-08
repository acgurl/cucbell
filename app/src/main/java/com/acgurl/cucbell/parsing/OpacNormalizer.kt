package com.acgurl.cucbell.parsing

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 图书馆 OPAC（lib.cuc.edu.cn）归一化：
 * - 检索：`/search-full-result.json` 的 result/data/pageNo/totalPage/total 信封；
 * - 详情：`/bookInfo_{recCtrlId}.html` 的服务端渲染 HTML；
 * - 借阅：`/reader-borrowinfo.json` 的 result/data 信封。
 */
object OpacNormalizer {

    private val META_REGEX = Regex(
        """<p>\s*([^<：:]{1,24})[：:]\s*<span[^>]*class=["']?space["']?[^>]*>(.*?)</span>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val TITLE_REGEX = Regex("""<h3[^>]*>(.*?)</h3>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val BORROW_COUNT_REGEX = Regex("""借阅[^<]{0,8}<span[^>]*>\s*(\d+)""")
    private val COLLECT_COUNT_REGEX = Regex("""收藏[^<]{0,8}<span[^>]*>\s*(\d+)""")
    private val HOLDINGS_TBODY_REGEX = Regex(
        """<tbody[^>]*id=["']?guancanglist["']?[^>]*>(.*?)</tbody>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val ROW_REGEX = Regex("""<tr[^>]*>(.*?)</tr>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val CELL_REGEX = Regex("""<td[^>]*>(.*?)</td>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val NUMERIC_ENTITY_REGEX = Regex("""&#(\d+);""")
    private val HEX_ENTITY_REGEX = Regex("""&#x([0-9a-fA-F]+);""")

    fun parseSearch(
        root: JsonObject,
        keyword: String,
        solrType: String,
        fallbackPage: Int,
    ): OpacSearchResult {
        val page = root["pageNo"].asInt() ?: fallbackPage
        val totalPages = (root["totalPage"].asInt() ?: 1).coerceAtLeast(1)
        val total = root["total"].asInt() ?: 0
        val rows = root["data"] as? JsonArray ?: JsonArray(emptyList())
        val items = rows.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val recCtrlId = obj["recCtrlId"].asText()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = obj["title"].asText()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            OpacBookSummary(
                recCtrlId = recCtrlId,
                title = title,
                authors = obj["authors"].asText()?.takeIf { it.isNotBlank() },
                isbn = obj["isn"].asText()?.takeIf { it.isNotBlank() },
                publisher = obj["publisher"].asText()?.takeIf { it.isNotBlank() },
                publishDate = obj["pubdateDate"].asText()?.takeIf { it.isNotBlank() },
                callNumber = obj["bookSearchNo"].asText()?.takeIf { it.isNotBlank() },
                holdingCount = obj["guancangCount"].asInt() ?: 0,
                availableCount = obj["kejieCount"].asInt() ?: 0,
            )
        }
        return OpacSearchResult(
            keyword = keyword,
            solrType = solrType,
            page = page,
            totalPages = totalPages,
            total = total,
            items = items,
        )
    }

    fun parseDetail(recCtrlId: String, html: String, fallbackTitle: String? = null): OpacBookDetail {
        val title = TITLE_REGEX.find(html)?.groupValues?.get(1)?.let(::cleanHtml)
            ?.takeIf { it.isNotBlank() }
            ?: fallbackTitle?.takeIf { it.isNotBlank() }
            ?: recCtrlId
        val metadata = META_REGEX.findAll(html)
            .mapNotNull { match ->
                val label = cleanHtml(match.groupValues[1])
                val value = cleanHtml(match.groupValues[2])
                if (label.isBlank() || value.isBlank()) null else OpacMeta(label, value)
            }
            .distinctBy { it.label to it.value }
            .toList()
        val summary = metadata.firstOrNull { it.label == "简介" || it.label == "内容简介" }?.value
        val borrowCount = BORROW_COUNT_REGEX.find(html)?.groupValues?.get(1)?.toIntOrNull()
        val collectCount = COLLECT_COUNT_REGEX.find(html)?.groupValues?.get(1)?.toIntOrNull()
        return OpacBookDetail(
            recCtrlId = recCtrlId,
            title = title,
            metadata = metadata.filterNot { it.label == "简介" || it.label == "内容简介" },
            summary = summary,
            borrowCount = borrowCount,
            collectCount = collectCount,
            holdings = parseHoldings(html),
        )
    }

    /**
     * 年度借阅趋势（`/bookBorrow.json?bookid=...`）：`data[]` 的 `operateDate` / `bcount`。
     * 按年份倒序（最新在前）便于在书目详情里自上而下阅读；非数字年份排在最后。
     */
    fun parseBorrowTrend(root: JsonObject): List<OpacBorrowTrendPoint> {
        val rows = root["data"] as? JsonArray ?: return emptyList()
        return rows.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val year = (obj["operateDate"] ?: obj["year"] ?: obj["date"])
                .asText()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val count = (obj["bcount"] ?: obj["count"]).asInt() ?: 0
            OpacBorrowTrendPoint(year = year, count = count)
        }
            .distinctBy { it.year }
            .sortedWith(
                compareByDescending<OpacBorrowTrendPoint> {
                    it.year.take(4).toIntOrNull() ?: Int.MIN_VALUE
                }.thenByDescending { it.year },
            )
    }

    fun parseHoldings(html: String): List<OpacHolding> {
        val body = HOLDINGS_TBODY_REGEX.find(html)?.groupValues?.get(1) ?: return emptyList()
        return ROW_REGEX.findAll(body).mapNotNull { rowMatch ->
            val cells = CELL_REGEX.findAll(rowMatch.groupValues[1])
                .map { cleanHtml(it.groupValues[1]) }
                .toList()
            if (cells.isEmpty() || cells.all { it.isBlank() }) return@mapNotNull null
            OpacHolding(
                branch = cells.getOrNull(0)?.takeIf { it.isNotBlank() },
                department = cells.getOrNull(1)?.takeIf { it.isNotBlank() },
                barcode = cells.getOrNull(2)?.takeIf { it.isNotBlank() },
                callNumber = cells.getOrNull(3)?.takeIf { it.isNotBlank() },
                accessionNumber = cells.getOrNull(4)?.takeIf { it.isNotBlank() },
                volume = cells.getOrNull(5)?.takeIf { it.isNotBlank() },
                status = cells.getOrNull(6)?.takeIf { it.isNotBlank() },
            )
        }.toList()
    }

    fun parseBorrowPage(root: JsonObject, fallbackPage: Int): OpacBorrowPage {
        val page = root["pageNo"].asInt() ?: fallbackPage
        val totalPages = (root["totalPage"].asInt() ?: 0).coerceAtLeast(0)
        val total = root["total"].asInt() ?: 0
        val rows = root["data"] as? JsonArray ?: JsonArray(emptyList())
        val items = rows.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val title = obj["title"].asText()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            OpacBorrowItem(
                recCtrlId = obj["recCtrlId"].asText()?.takeIf { it.isNotBlank() },
                title = title,
                isbn = obj["isn"].asText()?.takeIf { it.isNotBlank() },
                barcode = obj["bookBarcode"].asText()?.takeIf { it.isNotBlank() },
                callNumber = obj["bookSearchNo"].asText()?.takeIf { it.isNotBlank() },
                department = obj["depName"].asText()?.takeIf { it.isNotBlank() },
                status = obj["statusDesc"].asText()?.takeIf { it.isNotBlank() },
                dueDate = obj["mydate"].asText()?.takeIf { it.isNotBlank() },
                overdue = (obj["guoqi"].asInt() ?: 0) > 0,
            )
        }
        return OpacBorrowPage(page = page, totalPages = totalPages, total = total, items = items)
    }

    /** 逾期优先，其次按应还日期从近到远；无日期排最后。 */
    fun sortBorrowItems(items: List<OpacBorrowItem>): List<OpacBorrowItem> =
        items.sortedWith(
            compareByDescending<OpacBorrowItem> { it.overdue }
                .thenBy { dueSortKey(it.dueDate) },
        )

    private fun dueSortKey(raw: String?): String =
        raw?.trim()?.replace('/', '-')?.take(10)?.takeIf { it.isNotBlank() } ?: "9999-99-99"

    /** 汇文 WAF 人机检测页（无 Cookie 时返回 200 HTML）。 */
    fun isWafHtml(html: String?): Boolean {
        if (html.isNullOrBlank()) return false
        return html.contains("wengine-auth", ignoreCase = true) ||
            html.contains("真人检测中", ignoreCase = true) ||
            html.contains("自动检测请求", ignoreCase = true)
    }

    fun cleanHtml(fragment: String): String {
        var text = fragment
            .replace(Regex("""(?is)<script[^>]*>.*?</script>"""), " ")
            .replace(Regex("""(?is)<style[^>]*>.*?</style>"""), " ")
            .replace(Regex("""<[^>]+>"""), " ")
        text = text
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace(" ", " ")
        text = HEX_ENTITY_REGEX.replace(text) { match ->
            match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
        }
        text = NUMERIC_ENTITY_REGEX.replace(text) { match ->
            match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: match.value
        }
        return text.replace(Regex("""\s+"""), " ").trim()
    }
}

private fun JsonElement?.asText(): String? = (this as? JsonPrimitive)?.contentOrNull?.trim()

private fun JsonElement?.asInt(): Int? {
    val primitive = this as? JsonPrimitive ?: return null
    return primitive.intOrNull ?: primitive.contentOrNull?.trim()?.toIntOrNull()
}