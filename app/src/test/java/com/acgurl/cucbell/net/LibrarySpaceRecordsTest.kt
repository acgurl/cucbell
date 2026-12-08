package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.LibraryNormalizer
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LibrarySpaceRecordsTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private lateinit var server: MockWebServer
    private lateinit var spaceClient: LibrarySpaceClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val cookieStore = CookieStore(MemoryPersistence())
        val businessClient = UpstreamHttp.newClient(cookieStore, followRedirects = true)
        val origin = server.url("").toString().trimEnd('/')
        spaceClient = LibrarySpaceClient(businessClient, cookieStore = cookieStore, origin = origin)
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun authDispatcher(records: (String) -> MockResponse): Dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            val origin = server.url("").toString().trimEnd('/')
            return when {
                path.startsWith("/remote/static/sso/login") -> MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", "$origin/spa-v/?token=cas-1")
                path.startsWith("/spa-v/") -> MockResponse().setResponseCode(200).setBody("<html>ok</html>")
                path.startsWith("/spa/static/public/api/remoteCasLogin") -> MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"status":true,"code":200,"data":{"token":"biz-1"}}""")
                path.startsWith("/spa/static/api/user/") -> records(path)
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    @Test
    fun `records parses reservations breach and blacklist in one authenticated round`() = runTest {
        server.dispatcher = authDispatcher { path ->
            when {
                path.startsWith("/spa/static/api/user/getUserReservationList") -> MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {"status":true,"code":200,"data":{"totalCount":2,"currentPage":1,"pageSize":10,"totalPage":1,"pageList":[
                          {"id":"s1","room":"101","roomName":"研讨间A","seatNo":"A-01","onDate":"2026-12-10 00:00:00",
                           "begin":480,"end":720,"status":0,"statusDes":"预约成功","signDesc":"未签到",
                           "otherReservationList":[
                             {"fullName":"张三","username":"2026001","master":1},
                             {"name":"李四","studentId":"2026002","master":0}
                           ]}
                        ]}}
                        """.trimIndent(),
                    )
                path.startsWith("/spa/static/api/user/getUserBreachRecordList") -> MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {"status":true,"code":200,"data":{"totalCount":1,"pageList":[
                          {"id":"b1","reservation":"s0","roomName":"研讨间B","onDate":"2026-12-08",
                           "begin":540,"end":600,"createdDate":"2026-12-08 10:00","breachType":0}
                        ]}}
                        """.trimIndent(),
                    )
                path.startsWith("/spa/static/api/user/getUserBlackRecordList") -> MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {"status":true,"code":200,"data":{"totalCount":1,"pageList":[
                          {"id":"k1","createdDate":"2026-12-01","endDate":"2026-12-15","reason":"累计失约"}
                        ]}}
                        """.trimIndent(),
                    )
                else -> MockResponse().setResponseCode(404)
            }
        }

        val records = spaceClient.records(page = 1, pageSize = 10)

        assertTrue(records.sectionErrors.isEmpty())
        val reservations = records.reservations
        assertNotNull(reservations)
        assertEquals(2, reservations!!.total)
        assertEquals(1, reservations.items.size)
        val item = reservations.items[0]
        assertEquals("s1", item.id)
        assertEquals("研讨间A", item.roomName)
        assertEquals("A-01", item.seatNo)
        assertEquals("2026-12-10", item.date)
        assertEquals("08:00~12:00", item.timeRange)
        assertEquals(0, item.status)
        assertEquals("预约成功", item.statusLabel)
        assertEquals("未签到", item.signStatus)
        assertEquals(2, item.participants.size)
        assertEquals("张三", item.participants[0].name)
        assertEquals(true, item.participants[0].isMaster)
        assertEquals(false, item.participants[1].isMaster)

        val breach = records.breach
        assertNotNull(breach)
        assertEquals(1, breach!!.total)
        assertEquals("失约", breach.items[0].reason)
        assertEquals("09:00~10:00", breach.items[0].timeRange)

        val blacklist = records.blacklist
        assertNotNull(blacklist)
        assertEquals(1, blacklist!!.total)
        assertEquals("2026-12-15", blacklist.items[0].endDate)
        assertEquals("累计失约", blacklist.items[0].reason)
    }

    @Test
    fun `records keeps other sections when one section fails with upstream error`() = runTest {
        server.dispatcher = authDispatcher { path ->
            when {
                path.startsWith("/spa/static/api/user/getUserReservationList") -> MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"status":false,"code":500,"message":"预约服务繁忙"}""")
                path.startsWith("/spa/static/api/user/getUserBreachRecordList") -> MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"status":true,"code":200,"data":{"totalCount":0,"pageList":[]}}""")
                path.startsWith("/spa/static/api/user/getUserBlackRecordList") -> MockResponse()
                    .setResponseCode(500)
                    .setBody("boom")
                else -> MockResponse().setResponseCode(404)
            }
        }

        val records = spaceClient.records()

        assertEquals(2, records.sectionErrors.size)
        assertTrue(records.sectionErrors.any { it.startsWith("空间预约记录：") && it.contains("预约服务繁忙") })
        assertTrue(records.sectionErrors.any { it.startsWith("空间黑名单记录：") })
        assertNull(records.reservations)
        assertNull(records.blacklist)
        assertEquals(0, records.breach?.total)
    }

    @Test
    fun `records throws session expired when token rejected after reauth`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val origin = server.url("").toString().trimEnd('/')
                return when {
                    path.startsWith("/remote/static/sso/login") -> MockResponse()
                        .setResponseCode(302)
                        .addHeader("Location", "$origin/spa-v/?token=cas-1")
                    path.startsWith("/spa-v/") -> MockResponse().setResponseCode(200).setBody("<html>ok</html>")
                    path.startsWith("/spa/static/public/api/remoteCasLogin") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"status":true,"code":200,"data":{"token":"biz"}}""")
                    path.startsWith("/spa/static/api/user/") -> MockResponse()
                        .setResponseCode(401)
                        .setBody("""{"status":false,"code":401,"message":"登录失效"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val err = runCatching { spaceClient.records() }.exceptionOrNull()
        assertTrue(err is UpstreamException.SessionExpired)
    }

    @Test
    fun `normalizer maps space status enums and computes free slots`() {
        assertEquals("预约成功", LibraryNormalizer.spaceStatusLabel(0))
        assertEquals("失约", LibraryNormalizer.spaceStatusLabel(-3))
        assertEquals("使用中", LibraryNormalizer.spaceStatusLabel(4))
        assertNull(LibraryNormalizer.spaceStatusLabel(null))
        assertNull(LibraryNormalizer.spaceStatusLabel(99))

        assertEquals("08:00", LibraryNormalizer.minutesToHHMM(480))
        assertEquals("24:00", LibraryNormalizer.minutesToHHMM(1440))
        assertNull(LibraryNormalizer.minutesToHHMM(null))
        assertNull(LibraryNormalizer.minutesToHHMM(-1))

        val disable: JsonArray = buildJsonArray { add(buildJsonArray { add(JsonPrimitive(600)); add(JsonPrimitive(660)) }) }
        val slots = LibraryNormalizer.computeSpaceFreeSlots(
            open = 480,
            close = 720,
            disable = disable,
            minMinutes = 30,
        )
        assertEquals(2, slots.size)
        assertEquals("08:00", slots[0].start)
        assertEquals("10:00", slots[0].end)
        assertEquals(120, slots[0].durationMinutes)
        assertEquals("11:00", slots[1].start)
        assertEquals("12:00", slots[1].end)
    }

    @Test
    fun `parseSpaceRoom handles slice rooms with disabled intervals`() {
        val raw = buildJsonObject {
            put("id", "r1")
            put("name", "研讨间A")
            put("floor", "3F")
            put("galleryful", 8)
            put("timeType", "SLICE")
            put("bookPolicy", buildJsonObject { put("minTime", 30) })
            put(
                "roomTimeSliceDtoList",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("date", "2026-12-10")
                            put("openTime", 480)
                            put("closeTime", 720)
                            put("timeSlice", 30)
                            put("disableTime", buildJsonArray { add(buildJsonArray { add(JsonPrimitive(600)); add(JsonPrimitive(660)) }) })
                        },
                    )
                },
            )
        }
        val room = LibraryNormalizer.parseSpaceRoom(raw, "2026-12-10", "图书馆", "研讨间")
        assertNotNull(room)
        assertEquals("研讨间A", room!!.name)
        assertEquals(8, room.capacity)
        assertEquals("08:00", room.openTime)
        assertEquals("12:00", room.closeTime)
        assertEquals(2, room.freeSlots.size)
        assertEquals(180, room.availableMinutes)
    }
}
