package com.acgurl.cucbell.parsing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图书馆分区域余座解析测试：楼层、余座排序、电源与靠窗标记。
 */
class LibrarySeatAreasTest {

    private fun obj(raw: String): JsonObject =
        Json.parseToJsonElement(raw) as JsonObject

    @Test
    fun `areas are parsed sorted by free seats`() {
        val areas = LibraryNormalizer.parseSeatAreas(
            obj(
                """{"pageList":[
                    {"name":"三层自习区","floorName":"3F","seatTotal":100,"seatFree":12,"seatPower":1,"seatWindows":0},
                    {"name":"四层阅览区","floorName":"4F","seatTotal":80,"seatFree":45,"seatPower":0,"seatWindows":1}
                ]}""",
            ),
        )

        assertEquals(listOf("四层阅览区", "三层自习区"), areas.map { it.name })
        assertEquals("4F", areas.first().floor)
        assertEquals(45, areas.first().freeSeats)
        assertTrue(areas.first().hasWindow)
        assertTrue(areas[1].hasPower)
        assertEquals(12, areas[1].freeSeats)
        assertEquals(100, areas[1].totalSeats)
    }

    @Test
    fun `free seats are clamped and incomplete rows are skipped`() {
        val areas = LibraryNormalizer.parseSeatAreas(
            obj(
                """{"pageList":[
                    {"name":"溢出区","seatTotal":10,"seatFree":99},
                    {"name":"缺总量","seatFree":5},
                    {"seatTotal":20,"seatFree":5},
                    {"name":"无余座字段","seatTotal":30}
                ]}""",
            ),
        )

        assertEquals(1, areas.size)
        assertEquals(10, areas.single().freeSeats)
        assertEquals(10, areas.single().totalSeats)
    }

    @Test
    fun `missing page list yields no areas`() {
        assertTrue(LibraryNormalizer.parseSeatAreas(null).isEmpty())
        assertTrue(LibraryNormalizer.parseSeatAreas(obj("{}")).isEmpty())
        assertTrue(LibraryNormalizer.parseSeatAreas(obj("""{"pageList":[]}""")).isEmpty())
        assertNull(LibraryNormalizer.parseSeatAreasSummary(obj("""{"pageList":[]}""")))
    }

    @Test
    fun `area ratio counts occupied seats out of the total`() {
        val area = LibrarySeatArea(name = "三层", freeSeats = 40, totalSeats = 100)

        assertEquals(60, area.ratio?.current)
        assertEquals(100, area.ratio?.total)
        assertNull(LibrarySeatArea(name = "关闭", freeSeats = 0, totalSeats = 0).ratio)
    }
}