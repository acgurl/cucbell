package com.acgurl.cucbell.parsing

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 校园活动平台归一化纯函数（对照 cuc-cli `normalize/activity.js`）。
 *
 * 上游时间形如 `2026-12-08T18:30:00`；展示层只保留到分钟，
 * `00:00` 视为「只有日期」，避免列表里出现一串无意义的零点。
 */
object ActivityNormalizer {

    const val ACTIVITY_APP = "https://apps.cuc.edu.cn"

    private val TIME_REGEX = Regex("""^(\d{4}-\d{2}-\d{2})(?:[ T](\d{2}:\d{2}))?""")

    fun formatActivityTime(value: String?): String? {
        val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = TIME_REGEX.find(raw) ?: return raw
        val date = match.groupValues[1]
        val time = match.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() && it != "00:00" }
        return if (time == null) date else "$date $time"
    }

    fun absoluteCampusUrl(value: String?): String? {
        val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            return raw
        }
        return ACTIVITY_APP + if (raw.startsWith('/')) raw else "/$raw"
    }

    fun normalizeActivity(row: JsonObject): ActivitySummary = ActivitySummary(
        id = row.long("id"),
        title = row.string("title"),
        categoryId = row.long("category"),
        categoryName = row.string("category_name"),
        cover = absoluteCampusUrl(row.string("cover")),
        banner = absoluteCampusUrl(row.string("banner_image")),
        summary = row.string("summary"),
        location = row.string("location"),
        startTime = formatActivityTime(row.string("start_time")),
        endTime = formatActivityTime(row.string("end_time")),
        registrationStart = formatActivityTime(row.string("registration_start")),
        registrationEnd = formatActivityTime(row.string("registration_end")),
        maxParticipants = row.int("max_participants"),
        currentParticipants = row.int("current_participants"),
        availableSlots = row.int("available_slots"),
        statusCode = row.int("status"),
        statusLabel = row.string("status_label"),
        effectiveStatusCode = row.int("effective_status"),
        effectiveStatusLabel = row.string("effective_status_label"),
        hasCredit = row.bool("has_credit"),
        organizer = row.string("organizer_dept_name"),
        tags = row.stringList("tags"),
        registrationType = row.string("registration_type"),
        attachmentRequired = row.bool("attachment_required"),
        isFeatured = row.bool("is_featured"),
        isFavorited = row.bool("is_favorited"),
        myRegistrationStatus = row.int("user_registration_status"),
    )

    fun normalizeActivityDetail(row: JsonObject): ActivityDetail = ActivityDetail(
        summary = normalizeActivity(row),
        description = htmlToPlainText(row.string("description")).takeIf { it.isNotBlank() },
        content = htmlToPlainText(row.string("content")).takeIf { it.isNotBlank() },
        contactPerson = row.personName("contact_person"),
        targetAudience = row.string("target_audience"),
        cancelDeadlineHours = row.int("cancel_deadline_hrs"),
        requireCheckin = row.bool("require_checkin"),
        requireCheckout = row.bool("require_checkout"),
        allowAlumni = row.bool("allow_alumni"),
        createTime = formatActivityTime(row.string("create_datetime")),
        updateTime = formatActivityTime(row.string("update_datetime")),
        sessions = row.objects("sessions").map(::normalizeActivitySession),
    )

    fun normalizeActivitySession(row: JsonObject): ActivitySession = ActivitySession(
        id = row.long("id"),
        name = row.string("name") ?: row.string("title"),
        startTime = formatActivityTime(row.string("start_time")),
        endTime = formatActivityTime(row.string("end_time")),
    )

    fun normalizeActivityCategory(row: JsonObject): ActivityCategory = ActivityCategory(
        id = row.long("id"),
        name = row.string("name"),
        code = row.string("code"),
        icon = row.string("icon"),
        sort = row.int("sort"),
        active = row.bool("is_active", default = true),
    )

    fun normalizeActivityStats(row: JsonObject?): ActivityStats {
        val r = row ?: return ActivityStats()
        return ActivityStats(
            totalActivities = r.int("total_activities"),
            myRegistrations = r.int("my_registrations"),
            myWaitlist = r.int("my_waitlist"),
            myFavorites = r.int("my_favorites"),
            myCredits = r.int("my_credits"),
        )
    }

    fun normalizeActivityRegistration(row: JsonObject): ActivityRegistration = ActivityRegistration(
        id = row.long("id"),
        activityId = row.idField("activity"),
        title = row.string("activity_title"),
        cover = absoluteCampusUrl(row.string("activity_cover")),
        startTime = formatActivityTime(row.string("activity_start_time")),
        endTime = formatActivityTime(row.string("activity_end_time")),
        location = row.string("activity_location"),
        status = row.int("status"),
        statusLabel = row.string("status_label"),
        waitlistPosition = row.int("waitlist_position"),
        registeredAt = formatActivityTime(row.string("create_datetime")),
        sessions = row.objects("sessions").map(::normalizeActivitySession),
    )

    fun normalizeActivityFavorite(row: JsonObject): ActivityFavorite = ActivityFavorite(
        id = row.idField("activity") ?: row.long("id"),
        title = row.string("activity_title") ?: row.string("title"),
        cover = absoluteCampusUrl(row.string("activity_cover") ?: row.string("cover")),
        startTime = formatActivityTime(row.string("activity_start_time") ?: row.string("start_time")),
        endTime = formatActivityTime(row.string("activity_end_time") ?: row.string("end_time")),
        location = row.string("activity_location") ?: row.string("location"),
        categoryName = row.string("category_name"),
        favoritedAt = formatActivityTime(row.string("create_datetime")),
    )

    fun normalizeActivityTicket(row: JsonObject): ActivityTicket = ActivityTicket(
        id = row.long("id"),
        activityId = row.idField("activity") ?: row.long("activity_id"),
        ticketNo = row.string("ticket_no") ?: row.string("ticket_number") ?: row.string("ticket_code"),
        title = row.string("activity_title") ?: row.string("title"),
        cover = absoluteCampusUrl(row.string("activity_cover") ?: row.string("cover")),
        startTime = formatActivityTime(row.string("activity_start_time") ?: row.string("start_time")),
        endTime = formatActivityTime(row.string("activity_end_time") ?: row.string("end_time")),
        location = row.string("activity_location") ?: row.string("location"),
        sessionName = row.string("session_name") ?: (row["session"] as? JsonObject)?.string("name"),
        checkinStatus = row.string("checkin_status_label") ?: row.string("checkin_status"),
    )

    fun normalizeActivityCalendarEvent(row: JsonObject): ActivityCalendarEvent = ActivityCalendarEvent(
        id = row.long("activity_id") ?: row.long("id"),
        title = row.string("title"),
        location = row.string("location"),
        startTime = formatActivityTime(row.string("start_time")),
        endTime = formatActivityTime(row.string("end_time")),
        categoryName = row.string("category"),
        cover = absoluteCampusUrl(row.string("cover")),
        registrationStatus = row.int("registration_status"),
    )
}

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.personName(key: String): String? {
    val obj = this[key] as? JsonObject
    if (obj != null) return obj.string("name") ?: obj.string("contact_person")
    return string(key)
}

private fun JsonObject.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toDoubleOrNull()?.toLong()

/** 上游偶尔把关联对象直接展开为 `{id, title}`，同时兼容裸 ID。 */
private fun JsonObject.idField(key: String): Long? {
    long(key)?.let { return it }
    val nested = this[key] as? JsonObject ?: return null
    return nested.long("id") ?: nested.long("activity_id")
}

private fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toDoubleOrNull()?.toInt()

private fun JsonObject.bool(key: String, default: Boolean = false): Boolean {
    val raw = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase() ?: return default
    return when (raw) {
        "true", "1", "yes", "y" -> true
        "false", "0", "no", "n", "" -> false
        else -> default
    }
}

private fun JsonObject.objects(key: String): List<JsonObject> =
    (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

private fun JsonObject.stringList(key: String): List<String> =
    (this[key] as? JsonArray)?.mapNotNull { element ->
        when (element) {
            is JsonPrimitive -> element.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            is JsonObject -> element.string("name") ?: element.string("title")
            else -> null
        }
    } ?: emptyList()