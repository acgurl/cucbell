package com.acgurl.cucbell.parsing

import kotlinx.serialization.Serializable

/**
 * 校园活动平台（apps.cuc.edu.cn）只读模型。
 *
 * 字段与 cuc-cli 的 `normalize/activity.js` 对齐：时间统一格式化为
 * `yyyy-MM-dd` 或 `yyyy-MM-dd HH:mm`，封面等相对地址在归一化时补全。
 */
@Serializable
data class ActivitySummary(
    val id: Long? = null,
    val title: String? = null,
    val categoryId: Long? = null,
    val categoryName: String? = null,
    val cover: String? = null,
    val banner: String? = null,
    val summary: String? = null,
    val location: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val registrationStart: String? = null,
    val registrationEnd: String? = null,
    val maxParticipants: Int? = null,
    val currentParticipants: Int? = null,
    val availableSlots: Int? = null,
    val statusCode: Int? = null,
    val statusLabel: String? = null,
    val effectiveStatusCode: Int? = null,
    val effectiveStatusLabel: String? = null,
    val hasCredit: Boolean = false,
    val organizer: String? = null,
    val tags: List<String> = emptyList(),
    val registrationType: String? = null,
    val attachmentRequired: Boolean = false,
    val isFeatured: Boolean = false,
    val isFavorited: Boolean = false,
    val myRegistrationStatus: Int? = null,
) {
    val displayStatus: String?
        get() = effectiveStatusLabel?.takeIf { it.isNotBlank() }
            ?: statusLabel?.takeIf { it.isNotBlank() }

    val remainingSlots: Int?
        get() = availableSlots ?: if (maxParticipants != null && currentParticipants != null) {
            (maxParticipants - currentParticipants).coerceAtLeast(0)
        } else {
            null
        }
}

@Serializable
data class ActivitySession(
    val id: Long? = null,
    val name: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
)

@Serializable
data class ActivityDetail(
    val summary: ActivitySummary = ActivitySummary(),
    val description: String? = null,
    val content: String? = null,
    val contactPerson: String? = null,
    val targetAudience: String? = null,
    val cancelDeadlineHours: Int? = null,
    val requireCheckin: Boolean = false,
    val requireCheckout: Boolean = false,
    val allowAlumni: Boolean = false,
    val createTime: String? = null,
    val updateTime: String? = null,
    val sessions: List<ActivitySession> = emptyList(),
) {
    val body: String?
        get() = content?.takeIf { it.isNotBlank() } ?: description?.takeIf { it.isNotBlank() }
}

@Serializable
data class ActivityCategory(
    val id: Long? = null,
    val name: String? = null,
    val code: String? = null,
    val icon: String? = null,
    val sort: Int? = null,
    val active: Boolean = true,
)

@Serializable
data class ActivityStats(
    val totalActivities: Int? = null,
    val myRegistrations: Int? = null,
    val myWaitlist: Int? = null,
    val myFavorites: Int? = null,
    val myCredits: Int? = null,
)

@Serializable
data class ActivityHome(
    val stats: ActivityStats = ActivityStats(),
    val featured: List<ActivitySummary> = emptyList(),
    val upcoming: List<ActivitySummary> = emptyList(),
    val ongoing: List<ActivitySummary> = emptyList(),
    val categories: List<ActivityCategory> = emptyList(),
)

@Serializable
data class ActivityPage(
    val page: Int = 1,
    val pageSize: Int = 20,
    val total: Int = 0,
    val items: List<ActivitySummary> = emptyList(),
) {
    val totalPages: Int
        get() = if (pageSize <= 0) 0 else ((total + pageSize - 1) / pageSize)
}

@Serializable
data class ActivityRegistration(
    val id: Long? = null,
    val activityId: Long? = null,
    val title: String? = null,
    val cover: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val location: String? = null,
    val status: Int? = null,
    val statusLabel: String? = null,
    val waitlistPosition: Int? = null,
    val registeredAt: String? = null,
    val sessions: List<ActivitySession> = emptyList(),
)

@Serializable
data class ActivityFavorite(
    val id: Long? = null,
    val title: String? = null,
    val cover: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val location: String? = null,
    val categoryName: String? = null,
    val favoritedAt: String? = null,
)

@Serializable
data class ActivityTicket(
    val id: Long? = null,
    val activityId: Long? = null,
    val ticketNo: String? = null,
    val title: String? = null,
    val cover: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val location: String? = null,
    val sessionName: String? = null,
    val checkinStatus: String? = null,
)

@Serializable
data class ActivityCalendarEvent(
    val id: Long? = null,
    val title: String? = null,
    val location: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val categoryName: String? = null,
    val cover: String? = null,
    val registrationStatus: Int? = null,
)

/** 我的报名状态分组（上游 0/6 已报名、1 候补、2/3 已完成）。 */
enum class ActivityRegistrationFilter {
    ALL,
    REGISTERED,
    WAITLIST,
    COMPLETED;

    fun matches(status: Int?): Boolean = when (this) {
        ALL -> true
        REGISTERED -> status == 0 || status == 6
        WAITLIST -> status == 1
        COMPLETED -> status == 2 || status == 3
    }
}