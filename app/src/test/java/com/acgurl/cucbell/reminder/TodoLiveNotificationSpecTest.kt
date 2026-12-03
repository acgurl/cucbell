package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.parsing.ExamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 待办灵动岛/实况小窗通知规格测试。
 */
class TodoLiveNotificationSpecTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")
    private val hourMs = 3_600_000L

    @Test
    fun `notificationIdForTodo stays in reserved range and avoids fixed IDs`() {
        val ids = listOf(1L, 42L, 12345L, 999_999_999L, -1L)
        for (todoId in ids) {
            val nid = TodoLiveNotificationFormatter.notificationIdForTodo(todoId)
            assertTrue(nid >= TodoLiveNotificationFormatter.LIVE_NOTIFICATION_ID_BASE)
            assertTrue(
                nid < TodoLiveNotificationFormatter.LIVE_NOTIFICATION_ID_BASE +
                    TodoLiveNotificationFormatter.LIVE_NOTIFICATION_ID_SPAN,
            )
            assertNotEquals(TodoLiveNotificationFormatter.PREVIEW_NOTIFICATION_ID, nid)
            assertNotEquals(4101, nid)
            assertNotEquals(4102, nid)
        }
        assertEquals(
            TodoLiveNotificationFormatter.notificationIdForTodo(42L),
            TodoLiveNotificationFormatter.notificationIdForTodo(42L),
        )
    }

    @Test
    fun `computeUrgencyProgress increases monotonically as deadline approaches`() {
        assertEquals(5, TodoLiveNotificationFormatter.computeUrgencyProgress(72L * hourMs))
        assertEquals(5, TodoLiveNotificationFormatter.computeUrgencyProgress(48L * hourMs))
        assertEquals(35, TodoLiveNotificationFormatter.computeUrgencyProgress(24L * hourMs))
        assertEquals(50, TodoLiveNotificationFormatter.computeUrgencyProgress(12L * hourMs))
        assertEquals(85, TodoLiveNotificationFormatter.computeUrgencyProgress(1L * hourMs))
        assertEquals(92, TodoLiveNotificationFormatter.computeUrgencyProgress(30L * 60_000L))
        assertEquals(100, TodoLiveNotificationFormatter.computeUrgencyProgress(0L))
        assertEquals(100, TodoLiveNotificationFormatter.computeUrgencyProgress(-5_000L))

        val samples = listOf(48L, 36L, 24L, 12L, 6L, 2L, 1L).map { hours ->
            TodoLiveNotificationFormatter.computeUrgencyProgress(hours * hourMs)
        }
        for (i in 0 until samples.lastIndex) {
            assertTrue(samples[i] <= samples[i + 1])
        }
    }

    @Test
    fun `formatShortCriticalText returns null within 2h and under 7 chars beyond 2h`() {
        val now = ZonedDateTime.of(2026, 12, 3, 10, 0, 0, 0, shanghai).toInstant().toEpochMilli()

        assertNull(TodoLiveNotificationFormatter.formatShortCriticalText(now + 90L * 60_000L, now, shanghai))
        assertNull(TodoLiveNotificationFormatter.formatShortCriticalText(now + 2L * hourMs, now, shanghai))

        val sameDay = TodoLiveNotificationFormatter.formatShortCriticalText(now + 5L * hourMs, now, shanghai)
        assertEquals("今15:00", sameDay)
        assertTrue(sameDay!!.length < 7)

        val tomorrow = ZonedDateTime.of(2026, 12, 4, 9, 30, 0, 0, shanghai).toInstant().toEpochMilli()
        val tomorrowText = TodoLiveNotificationFormatter.formatShortCriticalText(tomorrow, now, shanghai)
        assertEquals("明09:30", tomorrowText)
        assertTrue(tomorrowText!!.length < 7)

        val later = ZonedDateTime.of(2026, 12, 7, 23, 59, 0, 0, shanghai).toInstant().toEpochMilli()
        val laterText = TodoLiveNotificationFormatter.formatShortCriticalText(later, now, shanghai)
        assertEquals("12/07", laterText)
        assertTrue(laterText!!.length < 7)
    }

    @Test
    fun `buildSpec returns null for expired or null deadline and formats valid todos`() {
        val now = ZonedDateTime.of(2026, 12, 3, 10, 0, 0, 0, shanghai).toInstant().toEpochMilli()

        val noDeadline = TodoEntity(id = 1L, title = "无截止", endAtEpoch = null, lastSeenAt = now)
        assertNull(TodoLiveNotificationFormatter.buildSpec(noDeadline, offsetHours = 1, nowEpoch = now, zoneId = shanghai))

        val expired = TodoEntity(id = 2L, title = "已过期", endAtEpoch = now - 1000L, lastSeenAt = now)
        assertNull(TodoLiveNotificationFormatter.buildSpec(expired, offsetHours = 1, nowEpoch = now, zoneId = shanghai))

        val urgentTodo = TodoEntity(
            id = 3L,
            courseName = "视听语言",
            title = "提交拉片报告",
            endAtEpoch = now + 45L * 60_000L,
            lastSeenAt = now,
        )
        val urgentSpec = TodoLiveNotificationFormatter.buildSpec(
            todo = urgentTodo,
            offsetHours = 1,
            nowEpoch = now,
            zoneId = shanghai,
        )
        assertNotNull(urgentSpec)
        urgentSpec!!
        assertTrue(urgentSpec.isUrgent)
        assertNull(urgentSpec.shortCriticalText)
        assertTrue(urgentSpec.title.startsWith("待办即将截止"))
        assertEquals("[视听语言] 提交拉片报告", urgentSpec.contentText)
        assertTrue(urgentSpec.timeoutAfterMillis >= 60_000L)

        val upcomingTodo = TodoEntity(
            id = 4L,
            courseName = "",
            title = "实验报告",
            endAtEpoch = now + 24L * hourMs,
            lastSeenAt = now,
        )
        val upcomingSpec = TodoLiveNotificationFormatter.buildSpec(
            todo = upcomingTodo,
            offsetHours = 24,
            nowEpoch = now,
            zoneId = shanghai,
        )
        assertNotNull(upcomingSpec)
        upcomingSpec!!
        assertFalse(upcomingSpec.isUrgent)
        assertEquals("待办还有 24 小时截止", upcomingSpec.title)
        assertEquals("实验报告", upcomingSpec.contentText)
        assertNotNull(upcomingSpec.shortCriticalText)
    }

    @Test
    fun `examLiveNotificationFormatter builds spec with room seat and short chip`() {
        val now = ZonedDateTime.of(2026, 12, 3, 10, 0, 0, 0, shanghai).toInstant().toEpochMilli()
        val exam = ExamItem(
            id = "EX1",
            courseName = "视听语言",
            room = "48教A203",
            seatNumber = "15",
            startAtEpoch = now + 5L * hourMs,
        )
        val spec = ExamLiveNotificationFormatter.buildSpec(exam, nowEpoch = now, zoneId = shanghai)
        assertNotNull(spec)
        spec!!
        assertEquals("视听语言 · 48教A203 · 座位 15", spec.contentText)
        assertEquals("今15:00", spec.shortCriticalText)
        assertTrue(spec.shortCriticalText!!.length < 7)
        assertTrue(spec.notificationId >= ExamLiveNotificationFormatter.EXAM_LIVE_NOTIFICATION_ID_BASE)

        val expired = exam.copy(startAtEpoch = now - 1_000L)
        assertNull(ExamLiveNotificationFormatter.buildSpec(expired, nowEpoch = now, zoneId = shanghai))
    }
}
