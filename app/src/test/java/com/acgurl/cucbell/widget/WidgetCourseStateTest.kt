package com.acgurl.cucbell.widget

import com.acgurl.cucbell.data.db.ClassEventEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 桌面小组件课程聚焦计算测试（设计 §6.7 / §11.1）。
 */
class WidgetCourseStateTest {

    private fun event(
        id: Long = 1L,
        date: String = "2026-12-08",
        startTime: String = "08:00",
        endTime: String = "09:00",
        displayName: String = "课程",
        room: String? = "一教101",
    ): ClassEventEntity = ClassEventEntity(
        id = id,
        teachingClassId = "T-$id",
        xnxqdm = "2026-1",
        courseName = displayName,
        displayName = displayName,
        date = date,
        startTime = startTime,
        endTime = endTime,
        startPeriod = 1,
        endPeriod = 1,
        room = room,
        weekNo = 1,
        weekday = 1,
        isAdjusted = false,
    )

    @Test
    fun `minutesOf parses HH mm and rejects malformed input`() {
        assertEquals(540, WidgetCourseState.minutesOf("09:00"))
        assertEquals(0, WidgetCourseState.minutesOf("00:00"))
        assertNull(WidgetCourseState.minutesOf("not-a-time"))
        assertNull(WidgetCourseState.minutesOf(null))
    }

    @Test
    fun `todayFocus prefers the ongoing class`() {
        val ongoing = event(startTime = "08:00", endTime = "09:00")
        val next = event(id = 2, startTime = "10:00", endTime = "11:00")

        assertSame(ongoing, WidgetCourseState.todayFocus(listOf(ongoing, next), 8 * 60 + 30))
    }

    @Test
    fun `todayFocus returns next class before it starts`() {
        val first = event(startTime = "08:00", endTime = "09:00")
        val second = event(id = 2, startTime = "10:00", endTime = "11:00")

        assertSame(second, WidgetCourseState.todayFocus(listOf(second, first), 9 * 60 + 30))
    }

    @Test
    fun `todayFocus returns null after the last class`() {
        val only = event(startTime = "08:00", endTime = "09:00")

        assertNull(WidgetCourseState.todayFocus(listOf(only), 10 * 60))
    }

    @Test
    fun `resolve falls back to tomorrow first class when today is done`() {
        val todayOnly = event(startTime = "08:00", endTime = "09:00")
        val tomorrowLate = event(id = 2, date = "2026-12-09", startTime = "14:00", endTime = "15:00")
        val tomorrowFirst = event(id = 3, date = "2026-12-09", startTime = "08:00", endTime = "09:00")

        val focus = WidgetCourseState.resolve(
            today = listOf(todayOnly),
            tomorrow = listOf(tomorrowLate, tomorrowFirst),
            nowMinutes = 10 * 60,
        )

        assertSame(tomorrowFirst, focus.event)
        assertFalse(focus.isCurrent)
        assertTrue(focus.isTomorrow)
    }

    @Test
    fun `resolve returns empty focus when both days have no class`() {
        val focus = WidgetCourseState.resolve(
            today = emptyList(),
            tomorrow = emptyList(),
            nowMinutes = 10 * 60,
        )

        assertNull(focus.event)
        assertFalse(focus.isCurrent)
        assertFalse(focus.isTomorrow)
    }

    @Test
    fun `resolve uses tomorrow when today has no class at all`() {
        val tomorrowOnly = event(id = 2, date = "2026-12-09", startTime = "09:00", endTime = "10:00")

        val focus = WidgetCourseState.resolve(
            today = emptyList(),
            tomorrow = listOf(tomorrowOnly),
            nowMinutes = 8 * 60,
        )

        assertSame(tomorrowOnly, focus.event)
        assertTrue(focus.isTomorrow)
    }

    @Test
    fun `focus calculation ignores events with malformed times`() {
        val malformed = event(id = 2, startTime = "bad", endTime = "also-bad")
        val valid = event(id = 3, startTime = "10:00", endTime = "11:00")

        assertSame(valid, WidgetCourseState.todayFocus(listOf(malformed, valid), 8 * 60))
    }
}