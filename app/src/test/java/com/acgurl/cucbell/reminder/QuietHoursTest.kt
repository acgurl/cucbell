package com.acgurl.cucbell.reminder

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 自定义免打扰时段测试（设置页可调，默认 22:00–08:00）。
 */
class QuietHoursTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun epoch(day: String, time: String): Long =
        ZonedDateTime.of(LocalDate.parse(day), LocalTime.parse(time), shanghai)
            .toInstant()
            .toEpochMilli()

    private fun quiet(time: String, start: Int, end: Int): Boolean =
        CampusReminderPlanner.isQuietHour(epoch("2026-12-08", time), start, end, shanghai)

    @Test
    fun `default window is still 22 to 8`() {
        assertTrue(CampusReminderPlanner.isQuietHour(epoch("2026-12-08", "22:00")))
        assertTrue(CampusReminderPlanner.isQuietHour(epoch("2026-12-08", "07:59")))
        assertFalse(CampusReminderPlanner.isQuietHour(epoch("2026-12-08", "08:00")))
        assertFalse(CampusReminderPlanner.isQuietHour(epoch("2026-12-08", "21:59")))
    }

    @Test
    fun `custom overnight window includes start and excludes end`() {
        assertTrue(quiet("23:00", start = 23, end = 7))
        assertTrue(quiet("06:59", start = 23, end = 7))
        assertFalse(quiet("22:59", start = 23, end = 7))
        assertFalse(quiet("07:00", start = 23, end = 7))
    }

    @Test
    fun `same day window works for daytime quiet hours`() {
        assertTrue(quiet("01:00", start = 1, end = 5))
        assertTrue(quiet("04:59", start = 1, end = 5))
        assertFalse(quiet("00:59", start = 1, end = 5))
        assertFalse(quiet("05:00", start = 1, end = 5))
        assertFalse(quiet("23:00", start = 1, end = 5))
    }

    @Test
    fun `equal start and end disable the window`() {
        (0..23).forEach { hour ->
            assertFalse(quiet("%02d:30".format(hour), start = 8, end = 8))
        }
    }
}
