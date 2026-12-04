package com.acgurl.cucbell.parsing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryAndClassroomNormalizerTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun `library normalizer parses engine2 object and primitive formats`() {
        val occObj = json.parseToJsonElement(
            """{"datas":[{"1":{"value":"512/2800"}}]}""",
        ).jsonObject
        val occ = LibraryNormalizer.parseEngineRatio(occObj)
        assertNotNull(occ)
        assertEquals(512, occ!!.current)
        assertEquals(2800, occ.total)
        assertEquals(2288, occ.remaining)

        val seatObj = json.parseToJsonElement(
            """{"datas":[{"1":"400/1200"}]}""",
        ).jsonObject
        val seats = LibraryNormalizer.parseEngineRatio(seatObj)
        assertNotNull(seats)
        assertEquals(400, seats!!.current)
        assertEquals(800, seats.remaining)

        val tempObj = json.parseToJsonElement(
            """{"results":[{"fields":[{"key":"平均温度","value":"23.5"}]}]}""",
        ).jsonObject
        assertEquals("23.5", LibraryNormalizer.parseAvgTemperature(tempObj))
        assertNull(LibraryNormalizer.parseRatio("invalid"))
        assertNull(LibraryNormalizer.parseRatio("0/0"))

        val validSeatRatio = LibraryNormalizer.parseRatio("123/3028")
        assertEquals(LibraryRatio(123, 3028), validSeatRatio)

        val nestedSeatObj = json.parseToJsonElement(
            """{"datas":{"datas":[{"1":{"value":"123/3028"}}],"totalRecords":1}}""",
        ).jsonObject
        val nestedSeats = LibraryNormalizer.parseEngineRatio(nestedSeatObj)
        assertEquals(LibraryRatio(123, 3028), nestedSeats)

        val nestedOccZeroObj = json.parseToJsonElement(
            """{"datas":{"datas":[{"1":{"value":"0/0"}}],"totalRecords":1}}""",
        ).jsonObject
        assertNull(LibraryNormalizer.parseEngineRatio(nestedOccZeroObj))
    }

    @Test
    fun `library normalizer parses double-nested engine2 news and aggregates seat areas`() {
        val nestedNewsObj = json.parseToJsonElement(
            """
            {
              "datas": {
                "pageNum": 2,
                "totalPage": 10,
                "totalRecords": 100,
                "datas": [
                  {
                    "url": "https://mp.weixin.qq.com/s/fallback",
                    "102": {"value": "书香校园阅读季"},
                    "103": {"value": "中传大阅城"},
                    "104": {"value": "2026-12-03 10:00"}
                  }
                ]
              }
            }
            """.trimIndent(),
        ).jsonObject
        val page = LibraryNormalizer.parseNewsPage(nestedNewsObj)
        assertEquals(2, page.page)
        assertEquals(10, page.totalPages)
        assertEquals(100, page.totalRecords)
        assertEquals(1, page.items.size)
        assertEquals("书香校园阅读季", page.items[0].title)
        assertEquals("https://mp.weixin.qq.com/s/fallback", page.items[0].url)
        assertEquals("中传大阅城", page.items[0].author)

        val areasObj = json.parseToJsonElement(
            """
            {
              "pageList": [
                {"name": "二层阅览区", "seatTotal": 1000, "seatFree": 850, "seatLock": 10},
                {"name": "三层阅览区", "seatTotal": 2028, "seatFree": 1730, "seatLock": 18}
              ]
            }
            """.trimIndent(),
        ).jsonObject
        val summary = LibraryNormalizer.parseSeatAreasSummary(areasObj)
        assertNotNull(summary)
        assertEquals(3028, summary!!.totalSeats)
        assertEquals(2580, summary.freeSeats)
        assertEquals(28, summary.lockedSeats)
        assertEquals(420, summary.usedSeats)
        assertEquals(3000, summary.openSeats)
        val ratio = summary.toRatio()
        assertEquals(LibraryRatio(420, 3000), ratio)
        assertEquals(summary.freeSeats, ratio!!.remaining)

        val emptyAreas = json.parseToJsonElement("""{"pageList":[]}""").jsonObject
        assertNull(LibraryNormalizer.parseSeatAreasSummary(emptyAreas))
        val zeroAreas = json.parseToJsonElement("""{"pageList":[{"seatTotal":0,"seatFree":0}]}""").jsonObject
        assertNull(LibraryNormalizer.parseSeatAreasSummary(zeroAreas))
    }

    @Test
    fun `library normalizer parses news and database detail with html cleanup`() {
        val newsObj = json.parseToJsonElement(
            """
            {
              "pageNum": 1,
              "totalPage": 3,
              "totalRecords": 32,
              "datas": [
                {
                  "101": {"value": "https://ilib.cuc.edu.cn/news/1"},
                  "102": {"value": "新馆开馆时间通知"},
                  "103": {"value": "图书馆"},
                  "104": {"value": "2026-12-01"}
                }
              ]
            }
            """.trimIndent(),
        ).jsonObject
        val page = LibraryNormalizer.parseNewsPage(newsObj)
        assertEquals(3, page.totalPages)
        assertEquals(1, page.items.size)
        assertEquals("新馆开馆时间通知", page.items[0].title)

        val dbObj = json.parseToJsonElement(
            """
            {
              "dbName": "中国知网",
              "dbIntro": {
                "dbIntro": "<p>中文期刊数据库<br/>覆盖全学科</p>",
                "importantNotification": "<p>校外请走校园网认证</p>"
              }
            }
            """.trimIndent(),
        ).jsonObject
        val portalsArr = json.parseToJsonElement(
            """
            [
              {"title": "入口2", "dbUrl": "https://example.com/2", "sortNum": 2},
              {"title": "入口1", "dbUrl": "https://example.com/1", "sortNum": 1}
            ]
            """.trimIndent(),
        ).jsonArray

        val detail = LibraryNormalizer.parseDatabaseDetail("10", dbObj, portalsArr)
        assertEquals("中国知网", detail.name)
        assertTrue(detail.introText!!.contains("中文期刊数据库"))
        assertEquals("校外请走校园网认证", detail.importantNotice)
        assertEquals(listOf("入口1", "入口2"), detail.portals.map { it.title })
    }

    @Test
    fun `classroom normalizer cleans building names, seats, and slot matrix`() {
        assertEquals("一教", ClassroomNormalizer.cleanBuildingName("教室借用（一教）"))
        assertEquals("48教", ClassroomNormalizer.cleanBuildingName("教室借用(48教)"))

        val (roomName, seats) = ClassroomNormalizer.parseRoomNameAndSeats("一教104@座位数量65")
        assertEquals("一教104", roomName)
        assertEquals(65, seats)

        val dObj = json.parseToJsonElement(
            """
            {
              "time": [
                {"id": "1", "str_time": "08:00-09:50", "start_time": "08:00", "end_time": "09:50"},
                {"id": "2", "str_time": "10:00-11:50", "start_time": "10:00", "end_time": "11:50"}
              ],
              "resource": [
                {"id": "r1", "name": "一教104@座位数量65"}
              ],
              "data": [
                {"resource_id": "r1", "time_id": "1", "status": 0},
                {"resource_id": "r1", "time_id": "2", "status": 3}
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val cal = ClassroomNormalizer.parseCalendar("33", "2026-12-04", dObj)
        assertEquals(2, cal.timeSlots.size)
        assertEquals(1, cal.rooms.size)
        assertEquals(1, cal.rooms[0].freeSlotCount())
        assertEquals(ClassroomSlotStatus.FREE, cal.rooms[0].statusFor("1"))
        assertEquals(ClassroomSlotStatus.FULL, cal.rooms[0].statusFor("2"))
        assertFalse(cal.isPastBookingCutoff())
    }

    @Test
    fun `classroom normalizer parses nested base buildings and detects past booking cutoff`() {
        val buildingsObj = json.parseToJsonElement(
            """
            {
              "data": [
                {"base": {"id": 1002, "name": "教室借用（立德楼1教1-3层）"}},
                {"id": 1206, "name": "教室借用（博学楼48教10层以上）"}
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val buildings = ClassroomNormalizer.parseBuildings(buildingsObj)
        assertEquals(2, buildings.size)
        assertEquals("1002", buildings[0].id)
        assertEquals("立德楼1教1-3层", buildings[0].name)
        assertEquals("1206", buildings[1].id)
        assertEquals("博学楼48教10层以上", buildings[1].name)

        val calObj = json.parseToJsonElement(
            """
            {
              "time": [
                {"id": 138728, "str_time": "08:00-08:50", "start_time": "08:00:00", "end_time": "08:50:00"},
                {"id": 138729, "str_time": "09:00-09:50", "start_time": "09:00:00", "end_time": "09:50:00"}
              ],
              "resource": [
                {"id": 12232, "name": "四十八教1003"}
              ],
              "data": [
                {"date": "2026-12-04", "resource_id": 12232, "time_id": 138728, "status": 2},
                {"date": "2026-12-04", "resource_id": 12232, "time_id": 138729, "status": 4},
                {"date": "2026-12-07", "resource_id": 12232, "time_id": 138728, "status": 0}
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val cal = ClassroomNormalizer.parseCalendar("1206", "2026-12-04", calObj)
        assertEquals(1, cal.rooms.size)
        assertEquals("12232", cal.rooms[0].id)
        assertEquals("四十八教1003", cal.rooms[0].name)
        assertNull(cal.rooms[0].seats)
        assertEquals(ClassroomSlotStatus.EXPIRED, cal.rooms[0].statusFor("138728"))
        assertEquals(ClassroomSlotStatus.DISABLED, cal.rooms[0].statusFor("138729"))
        assertTrue(cal.isPastBookingCutoff())
    }
}
