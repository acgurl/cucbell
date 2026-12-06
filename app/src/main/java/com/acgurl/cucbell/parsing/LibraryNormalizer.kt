package com.acgurl.cucbell.parsing

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 超星智慧图书馆门户（ilib.cuc.edu.cn）模型与归一化。
 */

@Serializable
data class LibraryRatio(
    val current: Int,
    val total: Int,
) {
    val remaining: Int get() = (total - current).coerceAtLeast(0)
    val occupancyRate: Float
        get() = if (total > 0) (current.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
}

@Serializable
data class LibraryOverview(
    val occupancy: LibraryRatio? = null,
    val seats: LibraryRatio? = null,
    val avgTemperature: String? = null,
    val occupancyEstimatedFromSeats: Boolean = false,
)

@Serializable
data class LibrarySeatSummary(
    val totalSeats: Int,
    val freeSeats: Int,
    val lockedSeats: Int,
    val usedSeats: Int,
) {
    val openSeats: Int get() = (totalSeats - lockedSeats).coerceAtLeast(usedSeats)

    fun toRatio(): LibraryRatio? {
        val capacity = openSeats
        if (capacity <= 0) return null
        return LibraryRatio(
            current = usedSeats.coerceIn(0, capacity),
            total = capacity,
        )
    }
}

@Serializable
data class LibrarySeatRecord(
    val id: String? = null,
    val receipt: String? = null,
    val location: String? = null,
    val seatLabel: String? = null,
    val date: String? = null,
    val timeRange: String? = null,
    val actualRange: String? = null,
    val awayRange: String? = null,
    val status: String? = null,
    val statusLabel: String? = null,
)

@Serializable
data class LibrarySeatBreach(
    val id: String? = null,
    val location: String? = null,
    val seatLabel: String? = null,
    val date: String? = null,
    val timeRange: String? = null,
    val reason: String? = null,
    val expired: Boolean? = null,
)

@Serializable
data class LibrarySeatRecordPage(
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 10,
    val items: List<LibrarySeatRecord> = emptyList(),
)

@Serializable
data class LibrarySeatBreachPage(
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 10,
    val items: List<LibrarySeatBreach> = emptyList(),
)

/** 本人在座位预约系统里的记录快照（当前生效 / 最近 / 历史分页 / 违约分页）。 */
@Serializable
data class LibrarySeatRecords(
    val current: LibrarySeatRecord? = null,
    val recent: List<LibrarySeatRecord> = emptyList(),
    val history: LibrarySeatRecordPage? = null,
    val breach: LibrarySeatBreachPage? = null,
    /** 单个分栏查询失败的说明；为空表示全部成功。 */
    val sectionErrors: List<String> = emptyList(),
)

@Serializable
data class LibraryNewsItem(
    val id: String,
    val title: String,
    val url: String? = null,
    val author: String? = null,
    val publishTime: String? = null,
    val coverUrl: String? = null,
)

@Serializable
data class LibraryNewsPage(
    val page: Int = 1,
    val totalPages: Int = 1,
    val totalRecords: Int = 0,
    val items: List<LibraryNewsItem> = emptyList(),
)

@Serializable
data class LibraryDatabase(
    val id: String,
    val name: String,
    val aliases: String? = null,
    val languages: String? = null,
    val procurementModes: String? = null,
    val resourceTypes: String? = null,
    val disciplines: String? = null,
    val trialStatus: String? = null,
    val trialStartTime: String? = null,
    val trialEndTime: String? = null,
    val isNew: Boolean = false,
)

@Serializable
data class LibraryDatabasePortal(
    val title: String,
    val url: String,
    val sortNum: Int = 0,
)

@Serializable
data class LibraryDatabaseDetail(
    val id: String,
    val name: String? = null,
    val introText: String? = null,
    val importantNotice: String? = null,
    val instructions: String? = null,
    val portals: List<LibraryDatabasePortal> = emptyList(),
)

object LibraryNormalizer {

    private val RATIO_RE = Regex("""(\d+)\s*/\s*(\d+)""")

    /** 座位预约 `status` 原始枚举到中文的映射（上游固定 8 个取值）。 */
    private val SEAT_STATUS_LABELS = mapOf(
        "CHECK_IN" to "履约中",
        "LEAVE_EARLY" to "早退",
        "AWAY" to "暂离",
        "RESERVE" to "预约",
        "STOP" to "已结束",
        "MISS" to "失约",
        "CANCEL" to "已取消",
        "NO_STOP" to "未签退",
    )

    /** 已知枚举返回中文，未知枚举原样返回，避免上游新增状态时界面空白。 */
    fun seatStatusLabel(status: String?): String? {
        val key = status?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return SEAT_STATUS_LABELS[key] ?: key
    }

    private fun formatSeatTimeRange(row: JsonObject): String? {
        val begin = row["makeBeginStr"].primitiveTextOrNull()
        val end = row["makeEndStr"].primitiveTextOrNull()
        return when {
            begin != null && end != null -> "$begin~$end"
            else -> begin ?: end
        }
    }

    /**
     * 归一化单条座位预约记录（当前生效 / 最近 / 历史）。
     * 上游在无预约时可能返回 `{}` 或 `null`，此时返回 null。
     */
    fun parseSeatRecord(obj: JsonObject?): LibrarySeatRecord? {
        if (obj == null) return null
        val status = obj["status"].primitiveTextOrNull()
        val id = obj["id"].primitiveTextOrNull()
        val receipt = obj["receipt"].primitiveTextOrNull()
        val location = obj["location"].primitiveTextOrNull()
        val seatLabel = obj["seatLabel"].primitiveTextOrNull()
        val date = obj["makeDateStr"].primitiveTextOrNull()
        if (id == null && receipt == null && location == null && seatLabel == null && date == null && status == null) {
            return null
        }
        return LibrarySeatRecord(
            id = id,
            receipt = receipt,
            location = location,
            seatLabel = seatLabel,
            date = date,
            timeRange = formatSeatTimeRange(obj),
            actualRange = obj["actualStr"].primitiveTextOrNull()?.replace('_', '~'),
            awayRange = obj["awayRange"].primitiveTextOrNull(),
            status = status,
            statusLabel = seatStatusLabel(status),
        )
    }

    fun parseSeatRecordList(array: JsonArray?): List<LibrarySeatRecord> {
        if (array == null) return emptyList()
        return array.mapNotNull { parseSeatRecord(it as? JsonObject) }
    }

    fun parseSeatRecordPage(
        dataObj: JsonObject?,
        page: Int = 1,
        pageSize: Int = 10,
    ): LibrarySeatRecordPage {
        val list = dataObj?.get("list") as? JsonArray
        val items = parseSeatRecordList(list)
        val total = dataObj?.get("count").primitiveIntOrNull() ?: items.size
        return LibrarySeatRecordPage(
            total = total.coerceAtLeast(items.size),
            page = page,
            pageSize = pageSize,
            items = items,
        )
    }

    /** 归一化单条违约记录；`reason` 依次回退到 `breachReason`、状态中文、原始状态。 */
    fun parseSeatBreach(obj: JsonObject?): LibrarySeatBreach? {
        if (obj == null) return null
        val status = obj["status"].primitiveTextOrNull()
        val id = obj["id"].primitiveTextOrNull()
        val location = obj["location"].primitiveTextOrNull()
        val seatLabel = obj["seatLabel"].primitiveTextOrNull()
        val date = obj["makeDateStr"].primitiveTextOrNull()
        if (id == null && location == null && seatLabel == null && date == null && status == null) {
            return null
        }
        return LibrarySeatBreach(
            id = id,
            location = location,
            seatLabel = seatLabel,
            date = date,
            timeRange = formatSeatTimeRange(obj),
            reason = obj["breachReason"].primitiveTextOrNull()
                ?: obj["reason"].primitiveTextOrNull()
                ?: seatStatusLabel(status),
            expired = obj["isExpire"].primitiveBooleanOrNull(),
        )
    }

    fun parseSeatBreachPage(
        dataObj: JsonObject?,
        page: Int = 1,
        pageSize: Int = 10,
    ): LibrarySeatBreachPage {
        val list = dataObj?.get("list") as? JsonArray
        val items = list.orEmpty().mapNotNull { parseSeatBreach(it as? JsonObject) }
        val total = dataObj?.get("count").primitiveIntOrNull() ?: items.size
        return LibrarySeatBreachPage(
            total = total.coerceAtLeast(items.size),
            page = page,
            pageSize = pageSize,
            items = items,
        )
    }

    /** 解析 `"512/2800"` 比率字符串，容错空白并将 `"0/0"` 等非正分母视为不可用。 */
    fun parseRatio(raw: String?): LibraryRatio? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = RATIO_RE.find(text) ?: return null
        val current = match.groupValues[1].toIntOrNull() ?: return null
        val total = match.groupValues[2].toIntOrNull() ?: return null
        if (total <= 0) return null
        return LibraryRatio(current = current.coerceAtLeast(0), total = total)
    }

    /**
     * 兼容超星 engine2 两层 `data.datas.datas` 真实响应与单层 `data.datas` 扁平结构。
     */
    private fun unwrapEngineContainer(dataObj: JsonObject?): JsonObject? =
        (dataObj?.get("datas") as? JsonObject) ?: dataObj

    /**
     * 提取超星 engine2 `datas[]` 行内字段：
     * 兼容 `{"value": "..."}` 对象与纯字符串两种格式。
     */
    fun extractEngineField(row: JsonObject?, fieldKey: String): String? {
        val elem = row?.get(fieldKey) ?: return null
        if (elem is JsonNull) return null
        return when (elem) {
            is JsonObject -> elem["value"].primitiveTextOrNull()
            is JsonPrimitive -> elem.primitiveTextOrNull()
            else -> null
        }
    }

    fun parseEngineRatio(dataObj: JsonObject?): LibraryRatio? {
        val container = unwrapEngineContainer(dataObj) ?: return null
        val rows = container["datas"] as? JsonArray ?: return null
        val first = rows.firstOrNull() as? JsonObject ?: return null
        val raw = extractEngineField(first, "1") ?: return null
        return parseRatio(raw)
    }

    fun parseAvgTemperature(dataObj: JsonObject?): String? {
        val results = dataObj?.get("results") as? JsonArray ?: return null
        val first = results.firstOrNull() as? JsonObject ?: return null
        val fields = first["fields"] as? JsonArray ?: return null
        for (item in fields) {
            val obj = item as? JsonObject ?: continue
            val key = obj["key"].primitiveTextOrNull()
            if (key == "平均温度") {
                return obj["value"].primitiveTextOrNull()
            }
        }
        return null
    }

    fun parseNewsPage(dataObj: JsonObject?, fallbackPage: Int = 1): LibraryNewsPage {
        val data = unwrapEngineContainer(dataObj) ?: JsonObject(emptyMap())
        val page = data["pageNum"].primitiveIntOrNull() ?: fallbackPage
        val totalPages = (data["totalPage"].primitiveIntOrNull() ?: 1).coerceAtLeast(1)
        val totalRecords = data["totalRecords"].primitiveIntOrNull() ?: 0
        val rows = data["datas"] as? JsonArray ?: JsonArray(emptyList())
        val items = rows.mapIndexedNotNull { index, elem ->
            val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
            val title = extractEngineField(obj, "102") ?: return@mapIndexedNotNull null
            val url = extractEngineField(obj, "101") ?: obj["url"].primitiveTextOrNull()
            val author = extractEngineField(obj, "103")
            val publishTime = extractEngineField(obj, "104")
            val coverUrl = extractEngineField(obj, "105")
            val id = url ?: "$page-$index-$title"
            LibraryNewsItem(
                id = id,
                title = title,
                url = url,
                author = author,
                publishTime = publishTime,
                coverUrl = coverUrl,
            )
        }
        return LibraryNewsPage(
            page = page,
            totalPages = totalPages,
            totalRecords = totalRecords,
            items = items,
        )
    }

    /** 汇总座位预约系统 `findRoomDuration` 返回的各楼层/区域实时座位占用。 */
    fun parseSeatAreasSummary(dataObj: JsonObject?): LibrarySeatSummary? {
        val pageList = dataObj?.get("pageList") as? JsonArray ?: return null
        var totalSeats = 0
        var freeSeats = 0
        var lockedSeats = 0
        var usedSeats = 0
        var validRows = 0
        for (elem in pageList) {
            val obj = elem as? JsonObject ?: continue
            val total = obj["seatTotal"].primitiveIntOrNull()?.takeIf { it >= 0 } ?: continue
            val free = (obj["seatFree"].primitiveIntOrNull() ?: continue).coerceAtLeast(0)
            val locked = (obj["seatLock"].primitiveIntOrNull() ?: 0).coerceAtLeast(0)
            val used = (total - free - locked).coerceAtLeast(0)
            totalSeats += total
            freeSeats += free
            lockedSeats += locked
            usedSeats += used
            validRows++
        }
        if (validRows == 0 || totalSeats <= 0) return null
        return LibrarySeatSummary(
            totalSeats = totalSeats,
            freeSeats = freeSeats,
            lockedSeats = lockedSeats,
            usedSeats = usedSeats,
        )
    }

    fun parseDatabases(dataArray: JsonArray?): List<LibraryDatabase> {
        if (dataArray == null) return emptyList()
        return dataArray.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"].primitiveTextOrNull() ?: return@mapNotNull null
            val name = obj["dbName"].primitiveTextOrNull() ?: return@mapNotNull null
            val newSign = obj["newSign"].primitiveTextOrNull()
            LibraryDatabase(
                id = id,
                name = name,
                aliases = obj["dbAliases"].primitiveTextOrNull(),
                languages = obj["languagesNames"].primitiveTextOrNull(),
                procurementModes = obj["procurementModesNames"].primitiveTextOrNull(),
                resourceTypes = obj["resTypeNames"].primitiveTextOrNull(),
                disciplines = obj["disciplineNames"].primitiveTextOrNull(),
                trialStatus = obj["trialStatus"].primitiveTextOrNull(),
                trialStartTime = obj["trialStartTime"].primitiveTextOrNull(),
                trialEndTime = obj["trialEndTime"].primitiveTextOrNull(),
                isNew = newSign == "1" || newSign.equals("true", ignoreCase = true),
            )
        }
    }

    fun parseDatabaseDetail(
        dbId: String,
        dbObj: JsonObject?,
        portalsArray: JsonArray?,
    ): LibraryDatabaseDetail {
        val name = dbObj?.get("dbName").primitiveTextOrNull()
        val dbIntroElem = dbObj?.get("dbIntro")
        var introHtml: String? = null
        var noticeHtml: String? = null
        var instructionsHtml: String? = null
        when (dbIntroElem) {
            is JsonPrimitive -> introHtml = dbIntroElem.primitiveTextOrNull()
            is JsonObject -> {
                introHtml = dbIntroElem["dbIntro"].primitiveTextOrNull()
                noticeHtml = dbIntroElem["importantNotification"].primitiveTextOrNull()
                instructionsHtml = dbIntroElem["instructions"].primitiveTextOrNull()
            }
            else -> Unit
        }

        val portals = (portalsArray ?: JsonArray(emptyList())).mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val url = obj["dbUrl"].primitiveTextOrNull() ?: return@mapNotNull null
            val title = obj["title"].primitiveTextOrNull() ?: "访问入口"
            val sortNum = obj["sortNum"].primitiveIntOrNull() ?: 0
            LibraryDatabasePortal(title = title, url = url, sortNum = sortNum)
        }.sortedBy { it.sortNum }

        return LibraryDatabaseDetail(
            id = dbId,
            name = name,
            introText = htmlToPlainText(introHtml).takeIf { it.isNotBlank() },
            importantNotice = htmlToPlainText(noticeHtml).takeIf { it.isNotBlank() },
            instructions = htmlToPlainText(instructionsHtml).takeIf { it.isNotBlank() },
            portals = portals,
        )
    }
}

private fun JsonElement?.primitiveTextOrNull(): String? {
    if (this == null || this is JsonNull) return null
    val prim = this as? JsonPrimitive ?: return null
    val content = prim.contentOrNull?.trim() ?: return null
    return content.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

private fun JsonElement?.primitiveIntOrNull(): Int? {
    if (this == null || this is JsonNull) return null
    val prim = this as? JsonPrimitive ?: return null
    return prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull()
}

private fun JsonElement?.primitiveBooleanOrNull(): Boolean? {
    if (this == null || this is JsonNull) return null
    val prim = this as? JsonPrimitive ?: return null
    return prim.booleanOrNull ?: when (prim.contentOrNull?.trim()?.lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }
}
