package com.acgurl.cucbell.parsing

import kotlinx.serialization.Serializable

/**
 * 图书馆 OPAC（lib.cuc.edu.cn，汇文书刊检索）只读模型。
 *
 * 上游检索走 JSON，书目详情是服务端渲染 HTML；这里只保留展示需要的字段。
 */

@Serializable
data class OpacBookSummary(
    val recCtrlId: String,
    val title: String,
    val authors: String? = null,
    val isbn: String? = null,
    val publisher: String? = null,
    val publishDate: String? = null,
    val callNumber: String? = null,
    val holdingCount: Int = 0,
    val availableCount: Int = 0,
) {
    val available: Boolean get() = availableCount > 0
}

@Serializable
data class OpacSearchResult(
    val keyword: String,
    val solrType: String,
    val page: Int,
    val totalPages: Int,
    val total: Int,
    val items: List<OpacBookSummary> = emptyList(),
)

@Serializable
data class OpacMeta(
    val label: String,
    val value: String,
)

@Serializable
data class OpacHolding(
    val branch: String? = null,
    val department: String? = null,
    val barcode: String? = null,
    val callNumber: String? = null,
    val accessionNumber: String? = null,
    val volume: String? = null,
    val status: String? = null,
) {
    /** 汇文馆藏状态中「在架可借 / 可借」视为可借；「在库阅览」不可借。 */
    val available: Boolean
        get() = status?.let { it.contains("可借") && !it.contains("不可借") } == true
}

@Serializable
data class OpacBorrowTrendPoint(
    val year: String,
    val count: Int = 0,
)

@Serializable
data class OpacBookDetail(
    val recCtrlId: String,
    val title: String,
    val metadata: List<OpacMeta> = emptyList(),
    val summary: String? = null,
    val borrowCount: Int? = null,
    val collectCount: Int? = null,
    val holdings: List<OpacHolding> = emptyList(),
    val borrowTrend: List<OpacBorrowTrendPoint> = emptyList(),
) {
    val availableCount: Int get() = holdings.count { it.available }
}

@Serializable
data class OpacBorrowItem(
    val recCtrlId: String? = null,
    val title: String,
    val isbn: String? = null,
    val barcode: String? = null,
    val callNumber: String? = null,
    val department: String? = null,
    val status: String? = null,
    val dueDate: String? = null,
    val overdue: Boolean = false,
)

@Serializable
data class OpacBorrowPage(
    val page: Int,
    val totalPages: Int,
    val total: Int,
    val items: List<OpacBorrowItem> = emptyList(),
)