package com.acgurl.cucbell.sync

import com.acgurl.cucbell.net.BkjwEnvelope
import com.acgurl.cucbell.net.RawPeriodRow
import com.acgurl.cucbell.net.RawScheduleRow
import com.acgurl.cucbell.net.RawTermConfigRow
import com.acgurl.cucbell.parsing.normalizePeriodRow
import com.acgurl.cucbell.parsing.normalizeScheduleRow
import com.acgurl.cucbell.parsing.normalizeTermConfig
import com.acgurl.cucbell.util.Dates
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 课表展开与日期换算单元测试（设计 §11.1，使用 2026-12-03 真实上游响应夹具）。
 */
class TimetableIngestorTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun fixture(name: String): String =
        javaClass.classLoader.getResourceAsStream(name)!!
            .bufferedReader().readText()
            .removePrefix("\uFEFF")

    @Test
    fun `weekNumberOf handles pre-term dates without integer truncation bug`() {
        val termStart = LocalDate.of(2026, 9, 7)
        assertEquals(0, Dates.weekNumberOf(LocalDate.of(2026, 9, 6), termStart))
        assertEquals(0, Dates.weekNumberOf(LocalDate.of(2026, 9, 1), termStart))
        assertEquals(1, Dates.weekNumberOf(LocalDate.of(2026, 9, 7), termStart))
        assertEquals(1, Dates.weekNumberOf(LocalDate.of(2026, 9, 13), termStart))
        assertEquals(2, Dates.weekNumberOf(LocalDate.of(2026, 9, 14), termStart))
        assertEquals(13, Dates.weekNumberOf(LocalDate.of(2026, 12, 3), termStart))
    }

    @Test
    fun `expandEvents produces sorted class events from real fixtures`() {
        val scheduleEnv = json.decodeFromString<BkjwEnvelope<RawScheduleRow>>(
            fixture("fixtures/raw/bkjw-cxxszhxqkb.json"),
        )
        val periodEnv = json.decodeFromString<BkjwEnvelope<RawPeriodRow>>(
            fixture("fixtures/raw/bkjw-jc.json"),
        )
        val configEnv = json.decodeFromString<BkjwEnvelope<RawTermConfigRow>>(
            fixture("fixtures/raw/bkjw-cxxljc.json"),
        )

        val slots = scheduleEnv.datas?.get("cxxszhxqkb")?.rows.orEmpty().map(::normalizeScheduleRow)
        val periods = periodEnv.datas?.get("jc")?.rows.orEmpty().map(::normalizePeriodRow)
        val termConfig = normalizeTermConfig(configEnv.datas?.get("cxxljc")?.rows?.firstOrNull())

        val events = TimetableIngestor.expandEvents(
            termCode = "2026-2027-1",
            termStart = termConfig.termStart,
            slots = slots,
            periods = periods,
        )

        assertTrue("应展开出课表事件", events.isNotEmpty())
        // 2026-12-03 为第 13 周周四
        val dec03Events = events.filter { it.date == "2026-12-03" }
        assertTrue("2026-12-03 应有排课", dec03Events.isNotEmpty())
        assertTrue(dec03Events.all { it.weekNo == 13 && it.weekday == 4 })
        // 排序验证：按日期 + 开始时间升序
        val sortedCheck = events.zipWithNext().all { (a, b) ->
            a.date < b.date || (a.date == b.date && a.startTime <= b.startTime)
        }
        assertTrue("事件流应按日期与开始时间有序", sortedCheck)
    }

    @Test
    fun `expandEvents preserves isAdjusted flag and period times`() {
        val slots = listOf(
            normalizeScheduleRow(
                RawScheduleRow(
                    courseCode = "C101",
                    sectionNumber = "01",
                    courseName = "视听语言",
                    weekday = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weekBits = "01", // 仅第2周
                    location = "一教101",
                    adjusted = 1,
                    teachingClassId = "TC1",
                ),
            ),
        )
        val periods = listOf(
            normalizePeriodRow(RawPeriodRow(dm = 1, mc = "第1节", startTime = "08:00", endTime = "08:45")),
            normalizePeriodRow(RawPeriodRow(dm = 2, mc = "第2节", startTime = "08:55", endTime = "09:40")),
        )

        val events = TimetableIngestor.expandEvents("2026-2027-1", "2026-09-07", slots, periods)
        assertEquals(1, events.size)
        val ev = events.first()
        assertEquals("2026-09-14", ev.date)
        assertEquals("08:00", ev.startTime)
        assertEquals("09:40", ev.endTime)
        assertTrue(ev.isAdjusted)
    }
}
