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
data class LibrarySeatArea(
    val name: String,
    val floor: String? = null,
    val freeSeats: Int,
    val totalSeats: Int,
    val hasPower: Boolean = false,
    val hasWindow: Boolean = false,
) {
    val ratio: LibraryRatio?
        get() = LibraryRatio(current = (totalSeats - freeSeats).coerceAtLeast(0), total = totalSeats)
            .takeIf { totalSeats > 0 }
}

@Serializable
data class LibraryOverview(
    val occupancy: LibraryRatio? = null,
    val seats: LibraryRatio? = null,
    val avgTemperature: String? = null,
    val occupancyEstimatedFromSeats: Boolean = false,
    /** 各楼层 / 区域的实时余座；空列表表示上游没给分区域数据。 */
    val seatAreas: List<LibrarySeatArea> = emptyList(),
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

// ---- 图书馆空间预约（rc.cuc.edu.cn/spa）----

@Serializable
data class LibrarySpaceParticipant(
    val name: String? = null,
    val studentId: String? = null,
    val isMaster: Boolean? = null,
)

@Serializable
data class LibrarySpaceReservation(
    val id: String? = null,
    val roomId: String? = null,
    val roomName: String? = null,
    val seatNo: String? = null,
    val date: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val timeRange: String? = null,
    val status: Int? = null,
    val statusLabel: String? = null,
    val signStatus: String? = null,
    val participants: List<LibrarySpaceParticipant> = emptyList(),
)

@Serializable
data class LibrarySpaceBreach(
    val id: String? = null,
    val reservationId: String? = null,
    val roomName: String? = null,
    val date: String? = null,
    val timeRange: String? = null,
    val createdAt: String? = null,
    val reason: String? = null,
)

@Serializable
data class LibrarySpaceBlacklist(
    val id: String? = null,
    val createdAt: String? = null,
    val endDate: String? = null,
    val reason: String? = null,
)

@Serializable
data class LibrarySpaceReservationPage(
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 10,
    val items: List<LibrarySpaceReservation> = emptyList(),
)

@Serializable
data class LibrarySpaceBreachPage(
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 10,
    val items: List<LibrarySpaceBreach> = emptyList(),
)

@Serializable
data class LibrarySpaceBlacklistPage(
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 10,
    val items: List<LibrarySpaceBlacklist> = emptyList(),
)

/** 本人在空间预约系统里的记录快照（预约 / 违约 / 黑名单）。 */
@Serializable
data class LibrarySpaceRecords(
    val reservations: LibrarySpaceReservationPage? = null,
    val breach: LibrarySpaceBreachPage? = null,
    val blacklist: LibrarySpaceBlacklistPage? = null,
    /** 单个分栏查询失败的说明；为空表示全部成功。 */
    val sectionErrors: List<String> = emptyList(),
)

/** 可预约时段（分钟数已格式化为 HH:MM）。 */
@Serializable
data class LibrarySpaceSlot(
    val start: String? = null,
    val end: String? = null,
    val durationMinutes: Int = 0,
)

/** 单个空间房间（研讨间 / 自习舱等）及其指定日期的可预约时段。 */
@Serializable
data class LibrarySpaceRoom(
    val id: String? = null,
    val name: String = "",
    val venueName: String? = null,
    val roomTypeName: String? = null,
    val floor: String? = null,
    val address: String? = null,
    val capacity: Int? = null,
    val openTime: String? = null,
    val closeTime: String? = null,
    val freeSlots: List<LibrarySpaceSlot> = emptyList(),
    val availableMinutes: Int = 0,
)

/** 某日可预约空间汇总。 */
@Serializable
data class LibrarySpaceAvailability(
    val date: String? = null,
    val availableDates: List<String> = emptyList(),
    val rooms: List<LibrarySpaceRoom> = emptyList(),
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

    /** 空间预约 `status` 原始数值枚举到中文的映射（上游固定 10 个取值）。 */
    private val SPACE_STATUS_LABELS = mapOf(
        -4 to "失约不计违约",
        -3 to "失约",
        -2 to "审核未通过",
        -1 to "已取消",
        0 to "预约成功",
        1 to "待审核",
        2 to "已结束",
        3 to "已完成",
        4 to "使用中",
        5 to "暂离",
    )

    fun spaceStatusLabel(status: Int?): String? = status?.let { SPACE_STATUS_LABELS[it] }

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

    /** 逐区域解析 `findRoomDuration` 返回的余座：楼层、区域名、空闲数、电源与靠窗标记。 */
    fun parseSeatAreas(dataObj: JsonObject?): List<LibrarySeatArea> {
        val pageList = dataObj?.get("pageList") as? JsonArray ?: return emptyList()
        return pageList.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj["name"].primitiveTextOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val total = obj["seatTotal"].primitiveIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            // 余座字段缺失时整行跳过：默认成 0 会把这个区域误报成「已满」
            val free = (obj["seatFree"].primitiveIntOrNull() ?: return@mapNotNull null).coerceAtLeast(0)
            LibrarySeatArea(
                name = name,
                floor = obj["floorName"].primitiveTextOrNull()?.trim()?.takeIf { it.isNotEmpty() },
                freeSeats = free.coerceAtMost(total),
                totalSeats = total,
                hasPower = obj["seatPower"].primitiveIntOrNull() == 1,
                hasWindow = obj["seatWindows"].primitiveIntOrNull() == 1,
            )
        }.sortedByDescending { it.freeSeats }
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

    // ---- 图书馆空间预约归一化 ----

    /** 将距离当天 00:00 的分钟数格式化为 HH:MM，支持 1440 表示 24:00。 */
    fun minutesToHHMM(minutes: Int?): String? {
        val value = minutes ?: return null
        if (value < 0 || value > 2880) return null
        return "%02d:%02d".format(value / 60, value % 60)
    }

    private fun formatSpaceTimeRange(start: String?, end: String?): String? = when {
        start != null && end != null -> "$start~$end"
        else -> start ?: end
    }

    private fun parseSpaceParticipant(obj: JsonObject?): LibrarySpaceParticipant? {
        val row = obj ?: return null
        val name = row["fullName"].primitiveTextOrNull()
            ?: row["name"].primitiveTextOrNull()
            ?: row["userName"].primitiveTextOrNull()
        val studentId = row["username"].primitiveTextOrNull()
            ?: row["userId"].primitiveTextOrNull()
            ?: row["studentId"].primitiveTextOrNull()
        if (name == null && studentId == null) return null
        val master = row["master"].primitiveIntOrNull()
        return LibrarySpaceParticipant(
            name = name,
            studentId = studentId,
            isMaster = master?.let { it == 1 },
        )
    }

    /** 归一化单条空间预约记录。 */
    fun parseSpaceReservation(obj: JsonObject?): LibrarySpaceReservation? {
        val row = obj ?: return null
        val id = row["id"].primitiveTextOrNull()
        val roomName = row["roomName"].primitiveTextOrNull()
        val date = row["onDate"].primitiveTextOrNull()?.take(10)
        val status = row["status"].primitiveIntOrNull()
        if (id == null && roomName == null && date == null && status == null) return null
        val start = minutesToHHMM(row["begin"].primitiveIntOrNull())
        val end = minutesToHHMM(row["end"].primitiveIntOrNull())
        val participants = (row["otherReservationList"] as? JsonArray)
            .orEmpty()
            .mapNotNull { parseSpaceParticipant(it as? JsonObject) }
        return LibrarySpaceReservation(
            id = id,
            roomId = row["room"].primitiveTextOrNull(),
            roomName = roomName,
            seatNo = row["seatNo"].primitiveTextOrNull(),
            date = date,
            startTime = start,
            endTime = end,
            timeRange = formatSpaceTimeRange(start, end),
            status = status,
            statusLabel = spaceStatusLabel(status) ?: row["statusDes"].primitiveTextOrNull(),
            signStatus = row["signDesc"].primitiveTextOrNull(),
            participants = participants,
        )
    }

    fun parseSpaceReservationList(array: JsonArray?): List<LibrarySpaceReservation> =
        array?.mapNotNull { parseSpaceReservation(it as? JsonObject) }.orEmpty()

    fun parseSpaceReservationPage(
        dataObj: JsonObject?,
        page: Int = 1,
        pageSize: Int = 10,
    ): LibrarySpaceReservationPage {
        val list = dataObj?.get("pageList") as? JsonArray
        val items = parseSpaceReservationList(list)
        val total = dataObj?.get("totalCount").primitiveIntOrNull() ?: items.size
        return LibrarySpaceReservationPage(
            total = total.coerceAtLeast(items.size),
            page = page,
            pageSize = pageSize,
            items = items,
        )
    }

    /** 归一化空间违约记录；`breachType` 覆盖原因文案（0 失约 / 1 签到人数不足）。 */
    fun parseSpaceBreach(obj: JsonObject?): LibrarySpaceBreach? {
        val row = obj ?: return null
        val id = row["id"].primitiveTextOrNull()
        val roomName = row["roomName"].primitiveTextOrNull()
        val date = row["onDate"].primitiveTextOrNull()?.take(10)
        if (id == null && roomName == null && date == null) return null
        val start = minutesToHHMM(row["begin"].primitiveIntOrNull())
        val end = minutesToHHMM(row["end"].primitiveIntOrNull())
        val breachType = row["breachType"].primitiveIntOrNull()
        return LibrarySpaceBreach(
            id = id,
            reservationId = row["reservation"].primitiveTextOrNull(),
            roomName = roomName,
            date = date,
            timeRange = formatSpaceTimeRange(start, end),
            createdAt = row["createdDate"].primitiveTextOrNull(),
            reason = when (breachType) {
                0 -> "失约"
                1 -> "签到人数不足"
                else -> row["reason"].primitiveTextOrNull()
            },
        )
    }

    fun parseSpaceBreachPage(
        dataObj: JsonObject?,
        page: Int = 1,
        pageSize: Int = 10,
    ): LibrarySpaceBreachPage {
        val list = dataObj?.get("pageList") as? JsonArray
        val items = list?.mapNotNull { parseSpaceBreach(it as? JsonObject) }.orEmpty()
        val total = dataObj?.get("totalCount").primitiveIntOrNull() ?: items.size
        return LibrarySpaceBreachPage(
            total = total.coerceAtLeast(items.size),
            page = page,
            pageSize = pageSize,
            items = items,
        )
    }

    /** 归一化空间黑名单记录。 */
    fun parseSpaceBlacklist(obj: JsonObject?): LibrarySpaceBlacklist? {
        val row = obj ?: return null
        val id = row["id"].primitiveTextOrNull()
        val createdAt = row["createdDate"].primitiveTextOrNull()
        val endDate = row["endDate"].primitiveTextOrNull()
        if (id == null && createdAt == null && endDate == null) return null
        return LibrarySpaceBlacklist(
            id = id,
            createdAt = createdAt,
            endDate = endDate,
            reason = row["reason"].primitiveTextOrNull(),
        )
    }

    fun parseSpaceBlacklistPage(
        dataObj: JsonObject?,
        page: Int = 1,
        pageSize: Int = 10,
    ): LibrarySpaceBlacklistPage {
        val list = dataObj?.get("pageList") as? JsonArray
        val items = list?.mapNotNull { parseSpaceBlacklist(it as? JsonObject) }.orEmpty()
        val total = dataObj?.get("totalCount").primitiveIntOrNull() ?: items.size
        return LibrarySpaceBlacklistPage(
            total = total.coerceAtLeast(items.size),
            page = page,
            pageSize = pageSize,
            items = items,
        )
    }

    private fun pickSpaceSlice(slices: JsonArray?, date: String?): JsonObject? {
        if (slices == null || slices.isEmpty()) return null
        if (date != null) {
            for (elem in slices) {
                val obj = elem as? JsonObject ?: continue
                if (obj["date"].primitiveTextOrNull() == date) return obj
            }
        }
        return slices.firstOrNull() as? JsonObject
    }

    private fun makeSpaceSlot(start: Int, end: Int): LibrarySpaceSlot =
        LibrarySpaceSlot(
            start = minutesToHHMM(start),
            end = minutesToHHMM(end),
            durationMinutes = (end - start).coerceAtLeast(0),
        )

    private fun mergeDisabledIntervals(open: Int, close: Int, disable: JsonArray?): List<Pair<Int, Int>> {
        val raw = mutableListOf<Pair<Int, Int>>()
        disable?.forEach { elem ->
            val pair = elem as? JsonArray ?: return@forEach
            val startMin = pair.getOrNull(0).primitiveIntOrNull() ?: return@forEach
            val endMin = pair.getOrNull(1).primitiveIntOrNull() ?: return@forEach
            val start = maxOf(open, startMin)
            val end = minOf(close, endMin)
            if (end > start) raw.add(start to end)
        }
        raw.sortWith(compareBy({ it.first }, { it.second }))
        val merged = mutableListOf<Pair<Int, Int>>()
        for (cur in raw) {
            val last = merged.lastOrNull()
            if (last != null && cur.first <= last.second) {
                if (cur.second > last.second) merged[merged.size - 1] = last.first to cur.second
            } else {
                merged.add(cur)
            }
        }
        return merged
    }

    /** 根据开放区间与禁用/已约区间计算可预约时段列表（端点用分钟整数）。 */
    fun computeSpaceFreeSlots(
        open: Int,
        close: Int,
        disable: JsonArray?,
        minMinutes: Int?,
    ): List<LibrarySpaceSlot> {
        if (close <= open) return emptyList()
        val minLen = maxOf(1, minMinutes ?: 1)
        val merged = mergeDisabledIntervals(open, close, disable)
        val free = mutableListOf<LibrarySpaceSlot>()
        var cursor = open
        for ((start, end) in merged) {
            if (start - cursor >= minLen) free.add(makeSpaceSlot(cursor, start))
            if (end > cursor) cursor = end
        }
        if (close - cursor >= minLen) free.add(makeSpaceSlot(cursor, close))
        return free
    }

    /** 归一化单个空间房间及其指定日期的可预约时段。 */
    fun parseSpaceRoom(
        raw: JsonObject?,
        date: String?,
        venueName: String?,
        roomTypeName: String?,
    ): LibrarySpaceRoom? {
        val row = raw ?: return null
        val policy = row["bookPolicy"] as? JsonObject
        val timeType = row["timeType"].primitiveTextOrNull() ?: "SLICE"
        val minDuration = policy?.get("minTime").primitiveIntOrNull()
        val slice = pickSpaceSlice(row["roomTimeSliceDtoList"] as? JsonArray, date)
        val fixed = row["roomTimeFixedDtoList"] as? JsonArray

        var openTime: String? = null
        var closeTime: String? = null
        var freeSlots: List<LibrarySpaceSlot> = emptyList()

        val openMin = slice?.get("openTime").primitiveIntOrNull()
        val closeMin = slice?.get("closeTime").primitiveIntOrNull()
        if (timeType == "FIXED" && !fixed.isNullOrEmpty()) {
            val slots = mutableListOf<LibrarySpaceSlot>()
            fixed.forEach { elem ->
                val obj = elem as? JsonObject ?: return@forEach
                if (obj["status"].primitiveBooleanOrNull() != true) return@forEach
                val start = obj["startMinute"].primitiveIntOrNull() ?: return@forEach
                val end = obj["endMinute"].primitiveIntOrNull() ?: return@forEach
                slots.add(makeSpaceSlot(start, end))
            }
            freeSlots = slots
            openTime = minutesToHHMM((fixed.firstOrNull() as? JsonObject)?.get("startMinute").primitiveIntOrNull())
            closeTime = minutesToHHMM((fixed.lastOrNull() as? JsonObject)?.get("endMinute").primitiveIntOrNull())
        } else if (openMin != null && closeMin != null) {
            openTime = minutesToHHMM(openMin)
            closeTime = minutesToHHMM(closeMin)
            freeSlots = computeSpaceFreeSlots(openMin, closeMin, slice?.get("disableTime") as? JsonArray, minDuration)
        }

        return LibrarySpaceRoom(
            id = row["id"].primitiveTextOrNull(),
            name = row["name"].primitiveTextOrNull() ?: "",
            venueName = venueName,
            roomTypeName = roomTypeName,
            floor = row["floor"].primitiveTextOrNull(),
            address = row["address"].primitiveTextOrNull(),
            capacity = row["galleryful"].primitiveIntOrNull(),
            openTime = openTime,
            closeTime = closeTime,
            freeSlots = freeSlots,
            availableMinutes = freeSlots.sumOf { it.durationMinutes },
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
