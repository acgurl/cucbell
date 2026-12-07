package com.acgurl.cucbell.parsing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityNormalizerTest {

    private val json = Json { isLenient = true }

    private fun obj(text: String) = json.parseToJsonElement(text).jsonObject

    @Test
    fun `formatActivityTime drops midnight and keeps minutes`() {
        assertEquals("2026-12-08 18:30", ActivityNormalizer.formatActivityTime("2026-12-08T18:30:00"))
        assertEquals("2026-12-08", ActivityNormalizer.formatActivityTime("2026-12-08T00:00:00"))
        assertEquals("2026-12-08", ActivityNormalizer.formatActivityTime("2026-12-08"))
        assertEquals("待定", ActivityNormalizer.formatActivityTime("待定"))
        assertEquals(null, ActivityNormalizer.formatActivityTime("  "))
    }

    @Test
    fun `normalizeActivity maps fields, relative cover and remaining slots`() {
        val item = ActivityNormalizer.normalizeActivity(
            obj(
                """
                {
                  "id": 53,
                  "title": "周末志愿活动",
                  "category": 2,
                  "category_name": "志愿服务",
                  "cover": "/media/activity/53.jpg",
                  "summary": "报名从速",
                  "location": "校医院",
                  "start_time": "2026-12-08T09:00:00",
                  "end_time": "2026-12-08T11:30:00",
                  "max_participants": 20,
                  "current_participants": 8,
                  "status": 1,
                  "status_label": "报名中",
                  "effective_status": 1,
                  "effective_status_label": "报名中",
                  "has_credit": true,
                  "organizer_dept_name": "校团委",
                  "tags": ["志愿", {"name": "实践"}],
                  "is_featured": true,
                  "user_registration_status": 0
                }
                """,
            ),
        )

        assertEquals(53L, item.id)
        assertEquals("2026-12-08 09:00", item.startTime)
        assertEquals("2026-12-08 11:30", item.endTime)
        assertEquals("https://apps.cuc.edu.cn/media/activity/53.jpg", item.cover)
        assertEquals(listOf("志愿", "实践"), item.tags)
        assertEquals(12, item.remainingSlots)
        assertTrue(item.hasCredit)
        assertTrue(item.isFeatured)
        assertEquals("报名中", item.displayStatus)
        assertEquals("https://apps.cuc.edu.cn", ActivityNormalizer.ACTIVITY_APP)
    }

    @Test
    fun `normalizeActivityDetail strips html and normalizes sessions`() {
        val detail = ActivityNormalizer.normalizeActivityDetail(
            obj(
                """
                {
                  "id": 7,
                  "title": "讲座",
                  "content": "<p>第一段&nbsp;内容</p><p>第二段</p><script>alert(1)</script>",
                  "description": "<div>摘要</div>",
                  "contact_person": {"name": "张老师"},
                  "target_audience": "全体学生",
                  "require_checkin": true,
                  "require_checkout": false,
                  "sessions": [
                    {"id": 1, "name": "第一场", "start_time": "2026-12-08T19:00:00", "end_time": "2026-12-08T20:30:00"}
                  ]
                }
                """,
            ),
        )

        assertEquals("讲座", detail.summary.title)
        assertTrue(detail.body.orEmpty().contains("第一段"))
        assertTrue(detail.body.orEmpty().contains("第二段"))
        assertFalse(detail.body.orEmpty().contains("<"))
        assertFalse(detail.body.orEmpty().contains("alert"))
        assertEquals("张老师", detail.contactPerson)
        assertEquals("全体学生", detail.targetAudience)
        assertTrue(detail.requireCheckin)
        assertFalse(detail.requireCheckout)
        assertEquals(1, detail.sessions.size)
        assertEquals("第一场", detail.sessions.first().name)
    }

    @Test
    fun `normalize mine lists keeps activity ids and statuses`() {
        val registration = ActivityNormalizer.normalizeActivityRegistration(
            obj(
                """
                {"id": 9, "activity": 53, "activity_title": "志愿", "status": 1,
                 "status_label": "候补", "waitlist_position": 3, "create_datetime": "2026-12-01T10:00:00"}
                """,
            ),
        )
        assertEquals(53L, registration.activityId)
        assertEquals(1, registration.status)
        assertEquals(3, registration.waitlistPosition)
        assertEquals("2026-12-01 10:00", registration.registeredAt)
        assertTrue(ActivityRegistrationFilter.WAITLIST.matches(registration.status))

        val favorite = ActivityNormalizer.normalizeActivityFavorite(
            obj("""{"id": 11, "activity": 53, "activity_title": "志愿", "category_name": "志愿服务"}"""),
        )
        assertEquals(53L, favorite.id)

        val ticket = ActivityNormalizer.normalizeActivityTicket(
            obj("""{"id": 3, "activity": 53, "ticket_no": "T-001", "activity_title": "志愿", "checkin_status_label": "未签到"}"""),
        )
        assertEquals(53L, ticket.activityId)
        assertEquals("T-001", ticket.ticketNo)
        assertEquals("未签到", ticket.checkinStatus)
    }

    @Test
    fun `normalize categories and stats tolerate missing fields`() {
        val category = ActivityNormalizer.normalizeActivityCategory(
            obj("""{"id": "4", "name": "讲座", "code": "lecture", "is_active": 0}"""),
        )
        assertEquals(4L, category.id)
        assertFalse(category.active)

        val stats = ActivityNormalizer.normalizeActivityStats(
            obj("""{"total_activities": 12, "my_registrations": 2, "my_credits": 5}"""),
        )
        assertEquals(12, stats.totalActivities)
        assertEquals(2, stats.myRegistrations)
        assertEquals(5, stats.myCredits)
        assertEquals(null, stats.myWaitlist)
    }
}