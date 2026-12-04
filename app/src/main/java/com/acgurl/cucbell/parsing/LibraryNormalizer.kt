package com.acgurl.cucbell.parsing

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
