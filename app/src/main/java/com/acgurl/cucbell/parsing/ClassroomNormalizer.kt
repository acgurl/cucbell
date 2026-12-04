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
 * 空闲教室预约系统（workflow.cuc.edu.cn/reservation）模型与归一化。
 */

@Serializable
data class ClassroomBuilding(
    val id: String,
    val name: String,
    val rawName: String,
)

@Serializable
data class ClassroomTimeSlot(
    val id: String,
    val label: String,
    val startTime: String? = null,
    val endTime: String? = null,
)

enum class ClassroomSlotStatus(val code: Int, val label: String) {
    FREE(0, "可借"),
    CLOSED(1, "未开放"),
    EXPIRED(2, "已过期"),
    FULL(3, "已约满"),
    DISABLED(4, "禁用"),
    UNKNOWN(-1, "未知"),
    ;

    companion object {
        fun fromCode(code: Int?): ClassroomSlotStatus =
            entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

@Serializable
data class ClassroomItem(
    val id: String,
    val name: String,
    val seats: Int? = null,
    val slotStatuses: Map<String, Int> = emptyMap(),
) {
    fun statusFor(slotId: String): ClassroomSlotStatus =
        ClassroomSlotStatus.fromCode(slotStatuses[slotId])

    fun freeSlotCount(): Int =
        slotStatuses.values.count { it == ClassroomSlotStatus.FREE.code }
}

@Serializable
data class ClassroomCalendar(
    val buildingId: String,
    val date: String,
    val timeSlots: List<ClassroomTimeSlot> = emptyList(),
    val rooms: List<ClassroomItem> = emptyList(),
) {
    /** 当日所有非禁用时段均已过期（受预约提前期限制，尚未或不再开放）。 */
    fun isPastBookingCutoff(): Boolean {
        if (rooms.isEmpty()) return false
        var hasExpired = false
        for (room in rooms) {
            for (code in room.slotStatuses.values) {
                when (ClassroomSlotStatus.fromCode(code)) {
                    ClassroomSlotStatus.FREE,
                    ClassroomSlotStatus.CLOSED,
                    ClassroomSlotStatus.FULL -> return false
                    ClassroomSlotStatus.EXPIRED -> hasExpired = true
                    ClassroomSlotStatus.DISABLED,
                    ClassroomSlotStatus.UNKNOWN -> Unit
                }
            }
        }
        return hasExpired
    }
}

object ClassroomNormalizer {

    private val BUILDING_WRAPPER_RE = Regex("""^教室借用[（(](.+?)[）)]$""")
    private val ROOM_SEATS_RE = Regex("""^(.+?)@座位数量\s*(\d+)$""")

    fun cleanBuildingName(rawName: String): String {
        val trimmed = rawName.trim()
        val match = BUILDING_WRAPPER_RE.find(trimmed)
        return match?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() } ?: trimmed
    }

    fun parseRoomNameAndSeats(rawName: String): Pair<String, Int?> {
        val trimmed = rawName.trim()
        val match = ROOM_SEATS_RE.find(trimmed)
        if (match != null) {
            val name = match.groupValues[1].trim()
            val seats = match.groupValues[2].toIntOrNull()
            return name to seats
        }
        val atIdx = trimmed.indexOf('@')
        if (atIdx > 0) {
            val name = trimmed.substring(0, atIdx).trim()
            val digits = Regex("""(\d+)""").find(trimmed.substring(atIdx))?.groupValues?.get(1)?.toIntOrNull()
            return name to digits
        }
        return trimmed to null
    }

    fun parseBuildings(dObj: JsonObject?): List<ClassroomBuilding> {
        val rows = dObj?.get("data") as? JsonArray ?: return emptyList()
        return rows.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val base = obj["base"] as? JsonObject ?: obj
            val id = base["id"].jsonTextOrNull() ?: obj["id"].jsonTextOrNull() ?: return@mapNotNull null
            val rawName = base["name"].jsonTextOrNull() ?: obj["name"].jsonTextOrNull() ?: return@mapNotNull null
            ClassroomBuilding(
                id = id,
                name = cleanBuildingName(rawName),
                rawName = rawName,
            )
        }
    }

    fun parseCalendar(
        buildingId: String,
        date: String,
        dObj: JsonObject?,
    ): ClassroomCalendar {
        val d = dObj ?: JsonObject(emptyMap())
        val timeArr = d["time"] as? JsonArray ?: JsonArray(emptyList())
        val resourceArr = d["resource"] as? JsonArray ?: JsonArray(emptyList())
        val dataArr = d["data"] as? JsonArray ?: JsonArray(emptyList())

        val timeSlots = timeArr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"].jsonTextOrNull() ?: return@mapNotNull null
            val start = obj["start_time"].jsonTextOrNull()
            val end = obj["end_time"].jsonTextOrNull()
            val strTime = obj["str_time"].jsonTextOrNull()
            val label = strTime ?: if (start != null && end != null) "$start-$end" else id
            ClassroomTimeSlot(
                id = id,
                label = label,
                startTime = start,
                endTime = end,
            )
        }

        val statusByRoom = HashMap<String, MutableMap<String, Int>>()
        for (elem in dataArr) {
            val obj = elem as? JsonObject ?: continue
            val rowDate = obj["date"].jsonTextOrNull()
            if (rowDate != null && rowDate != date) continue
            val resId = obj["resource_id"].jsonTextOrNull() ?: continue
            val timeId = obj["time_id"].jsonTextOrNull() ?: continue
            val status = obj["status"].jsonIntOrNull() ?: continue
            statusByRoom.getOrPut(resId) { LinkedHashMap() }[timeId] = status
        }

        val rooms = resourceArr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"].jsonTextOrNull() ?: return@mapNotNull null
            val rawName = obj["name"].jsonTextOrNull() ?: return@mapNotNull null
            val (name, seats) = parseRoomNameAndSeats(rawName)
            ClassroomItem(
                id = id,
                name = name,
                seats = seats,
                slotStatuses = statusByRoom[id].orEmpty(),
            )
        }

        return ClassroomCalendar(
            buildingId = buildingId,
            date = date,
            timeSlots = timeSlots,
            rooms = rooms,
        )
    }
}

private fun JsonElement?.jsonTextOrNull(): String? {
    if (this == null || this is JsonNull) return null
    val prim = this as? JsonPrimitive ?: return null
    val content = prim.contentOrNull?.trim() ?: return null
    return content.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

private fun JsonElement?.jsonIntOrNull(): Int? {
    if (this == null || this is JsonNull) return null
    val prim = this as? JsonPrimitive ?: return null
    return prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull()
}
