package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.LibraryRatio
import kotlinx.coroutines.test.runTest
import okhttp3.CookieJar
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class FirstBatchClientsMockWebServerTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private lateinit var server: MockWebServer
    private lateinit var cookieStore: CookieStore
    private lateinit var bkjwClient: BkjwClient
    private lateinit var libraryClient: LibraryClient
    private lateinit var librarySeatClient: LibrarySeatClient
    private lateinit var classroomClient: ClassroomClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        cookieStore = CookieStore(MemoryPersistence())
        val businessClient = UpstreamHttp.newClient(cookieStore, followRedirects = true)
        val publicClient = UpstreamHttp.newClient(CookieJar.NO_COOKIES, followRedirects = true)
        val origin = server.url("").toString().trimEnd('/')
        bkjwClient = BkjwClient(businessClient, origin = origin)
        libraryClient = LibraryClient(publicClient, origin = origin)
        librarySeatClient = LibrarySeatClient(businessClient, cookieStore = cookieStore, origin = origin)
        classroomClient = ClassroomClient(businessClient, origin = "$origin/reservation")
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun `bkjwClient isolates shell cache per app and handles 403 role init on exam app`() = runTest {
        // 1. 首次调用考试接口返回 403
        server.enqueue(MockResponse().setResponseCode(403))
        // 2. 壳页返回 APPID
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """<html><script>var cfg = { APPID: "987654", XH: "202600000001" };</script></html>""",
            ),
        )
        // 3. getAppConfig 返回角色菜单
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"HEADER":{"dropMenu":[{"id":"student_role","active":true}]}}""",
            ),
        )
        // 4. changeAppRole 成功
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"success":true}"""),
        )
        // 5. 重试考试接口成功
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "code": "0",
                  "datas": {
                    "cxxsksap": {
                      "rows": [
                        {"KCM": "数字媒体技术", "KSRQ": "2026-12-21", "KSSJMS": "09:00-11:00", "JASMC": "48教A101", "ZWH": "12"}
                      ],
                      "extParams": {"code": 1}
                    }
                  }
                }
                """.trimIndent(),
            ),
        )

        val rows = bkjwClient.examRows("2026-2027-1")
        assertEquals(1, rows.size)
        assertEquals("数字媒体技术", rows[0].courseName)

        val req1 = server.takeRequest()
        assertTrue(req1.path!!.contains("/studentWdksapApp/WdksapController/cxxsksap.do"))
        val req2 = server.takeRequest()
        assertTrue(req2.path!!.contains("/studentWdksapApp/*default/index.do"))
        val req3 = server.takeRequest()
        assertTrue(req3.path!!.contains("/funauthapp/api/getAppConfig/studentWdksapApp-987654.do"))
        val req4 = server.takeRequest()
        assertTrue(req4.path!!.contains("/funauthapp/api/changeAppRole/studentWdksapApp/student_role.do"))
        val req5 = server.takeRequest()
        assertTrue(req5.path!!.contains("/studentWdksapApp/WdksapController/cxxsksap.do"))
    }

    @Test
    fun `bkjwClient paginates grades across multiple pages`() = runTest {
        val page1Rows = (1..100).joinToString(",") { idx ->
            """{"XNXQDM":"2026-2027-1","KCH":"C$idx","KCM":"课程$idx","ZCJ":90,"XFJD":4.0,"XF":2.0,"SFYX":"1","SFJG":"1"}"""
        }
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":"0","datas":{"xscjcx":{"totalSize":101,"rows":[$page1Rows],"extParams":{"code":1}}}}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":"0","datas":{"xscjcx":{"totalSize":101,"rows":[{"XNXQDM":"2026-2027-1","KCH":"C101","KCM":"课程101","ZCJ":85}],"extParams":{"code":1}}}}""",
            ),
        )

        val grades = bkjwClient.gradeRows()
        assertEquals(101, grades.size)
        assertEquals("课程101", grades.last().courseName)
    }

    @Test
    fun `libraryClient fetches overview with partial tolerance`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains(LibraryClient.ENGINE_OCCUPANCY) -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"datas":[{"1":{"value":"600/2400"}}]}}""")
                    path.contains(LibraryClient.ENGINE_SEATS) -> MockResponse().setResponseCode(500)
                    path.contains("/app/zcwlw/avg-temperature") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"results":[{"fields":[{"key":"平均温度","value":"22.8"}]}]}}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val overview = libraryClient.overview()
        assertEquals(600, overview.occupancy?.current)
        assertEquals(2400, overview.occupancy?.total)
        assertFalse(overview.occupancyEstimatedFromSeats)
        assertEquals("22.8", overview.avgTemperature)
    }

    @Test
    fun `libraryClient handles double-nested responses and estimates occupancy from seats when 0_0`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains(LibraryClient.ENGINE_OCCUPANCY) -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"datas":{"datas":[{"1":{"value":"0/0"}}],"totalRecords":1}}}""")
                    path.contains(LibraryClient.ENGINE_SEATS) -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"datas":{"datas":[{"1":{"value":"123/3028"}}],"totalRecords":1}}}""")
                    path.contains("/app/zcwlw/avg-temperature") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"results":[{"fields":[{"key":"平均温度","value":"24.2"}]}]}}""")
                    path.contains(LibraryClient.ENGINE_NEWS) -> MockResponse()
                        .setResponseCode(200)
                        .setBody(
                            """
                            {
                              "code": 1,
                              "data": {
                                "datas": {
                                  "pageNum": 1,
                                  "totalPage": 2,
                                  "totalRecords": 20,
                                  "datas": [
                                    {
                                      "101": {"value": "https://mp.weixin.qq.com/s/test"},
                                      "102": {"value": "馆内讲座通知"},
                                      "103": {"value": "中传大阅城"},
                                      "104": {"value": "2026-12-04 10:00"}
                                    }
                                  ]
                                }
                              }
                            }
                            """.trimIndent(),
                        )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val overview = libraryClient.overview()
        assertEquals(LibraryRatio(123, 3028), overview.occupancy)
        assertEquals(LibraryRatio(123, 3028), overview.seats)
        assertTrue(overview.occupancyEstimatedFromSeats)
        assertEquals("24.2", overview.avgTemperature)

        val news = libraryClient.news(page = 1, pageSize = 10)
        assertEquals(2, news.totalPages)
        assertEquals(1, news.items.size)
        assertEquals("馆内讲座通知", news.items[0].title)
        assertEquals("https://mp.weixin.qq.com/s/test", news.items[0].url)
        assertEquals("中传大阅城", news.items[0].author)
        assertEquals("2026-12-04 10:00", news.items[0].publishTime)
    }

    @Test
    fun `librarySeatClient authenticates with AES-HMAC and aggregates room seats`() = runTest {
        val origin = server.url("").toString().trimEnd('/')
        val key = "1234567890abcdef"
        val iv = "fedcba0987654321"
        val initPlain = "init-hmac-secret"
        val userPlain = "user-hmac-secret"
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "AES"), IvParameterSpec(iv.toByteArray(StandardCharsets.UTF_8)))
        val initCipherB64 = Base64.getEncoder().encodeToString(cipher.doFinal(initPlain.toByteArray(StandardCharsets.UTF_8)))
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "AES"), IvParameterSpec(iv.toByteArray(StandardCharsets.UTF_8)))
        val userCipherB64 = Base64.getEncoder().encodeToString(cipher.doFinal(userPlain.toByteArray(StandardCharsets.UTF_8)))

        val capturedHmacHeaders = mutableListOf<Triple<String, String, String>>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/jsq/static/public/cg/getSysSet/PC" -> MockResponse()
                        .setResponseCode(200)
                        .setBody(
                            """
                            {
                              "status": true,
                              "code": 200,
                              "data": {
                                "hmac": 1,
                                "hmacKey": "$initCipherB64",
                                "makePrefix": "$key",
                                "makeSuffix": "$iv",
                                "vueConfig": {
                                  "CASSSERVICE": "$origin/rem",
                                  "VUESERVICE": "$origin/jsq-v"
                                }
                              }
                            }
                            """.trimIndent(),
                        )
                    path.startsWith("/rem/static/sso/login") -> MockResponse()
                        .setResponseCode(302)
                        .addHeader("Location", "$origin/jsq-v/?token=cas-ticket-1")
                    path.startsWith("/jsq-v/") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("<html>ok</html>")
                    path == "/jsq/static/public/auth/cas/cas-ticket-1" -> {
                        val reqId = request.getHeader("X-request-id").orEmpty()
                        val reqDate = request.getHeader("X-request-date").orEmpty()
                        val sig = request.getHeader("X-hmac-request-key").orEmpty()
                        capturedHmacHeaders.add(Triple(reqId, reqDate, sig))
                        assertEquals(expectedHmac(initPlain, reqId, reqDate), sig)
                        MockResponse()
                            .setResponseCode(200)
                            .setBody(
                                """{"status":true,"code":200,"data":{"token":"biz-tok-1","userInfoRes":{"hmacKey":"$userCipherB64"}}}""",
                            )
                    }
                    path == "/jsq/static/frontApi/res/buildingFloorDate" -> {
                        val reqId = request.getHeader("X-request-id").orEmpty()
                        val reqDate = request.getHeader("X-request-date").orEmpty()
                        val sig = request.getHeader("X-hmac-request-key").orEmpty()
                        assertEquals("biz-tok-1", request.getHeader("token"))
                        assertEquals(expectedHmac(userPlain, reqId, reqDate), sig)
                        MockResponse()
                            .setResponseCode(200)
                            .setBody("""{"status":true,"code":200,"data":{"buildings":[{"id":"b1","name":"图书馆"}],"dates":["2026-12-04"]}}""")
                    }
                    path.startsWith("/jsq/static/frontApi/res/findRoomDuration/b1/") -> {
                        val reqId = request.getHeader("X-request-id").orEmpty()
                        val reqDate = request.getHeader("X-request-date").orEmpty()
                        val sig = request.getHeader("X-hmac-request-key").orEmpty()
                        assertEquals(expectedHmac(userPlain, reqId, reqDate), sig)
                        MockResponse()
                            .setResponseCode(200)
                            .setBody(
                                """
                                {
                                  "status": true,
                                  "code": 200,
                                  "data": {
                                    "pageList": [
                                      {"seatTotal": 1000, "seatFree": 850, "seatLock": 10},
                                      {"seatTotal": 2028, "seatFree": 1730, "seatLock": 18}
                                    ]
                                  }
                                }
                                """.trimIndent(),
                            )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val summary = librarySeatClient.todaySeatSummary()
        assertNotNull(summary)
        assertEquals(3028, summary!!.totalSeats)
        assertEquals(2580, summary.freeSeats)
        assertEquals(28, summary.lockedSeats)
        assertEquals(420, summary.usedSeats)
        assertEquals(1, capturedHmacHeaders.size)
    }

    @Test
    fun `librarySeatClient refreshes expired token on code 20003 and retries`() = runTest {
        val origin = server.url("").toString().trimEnd('/')
        var authCount = 0
        var metaCalls = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/jsq/static/public/cg/getSysSet/PC" -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"status":true,"code":200,"data":{"hmac":0,"vueConfig":{"CASSSERVICE":"$origin/rem","VUESERVICE":"$origin/jsq-v"}}}""")
                    path.startsWith("/rem/static/sso/login") -> {
                        authCount++
                        MockResponse()
                            .setResponseCode(302)
                            .addHeader("Location", "$origin/jsq-v/?token=cas-$authCount")
                    }
                    path.startsWith("/jsq-v/") -> MockResponse().setResponseCode(200).setBody("<html>ok</html>")
                    path.startsWith("/jsq/static/public/auth/cas/") -> {
                        val tok = if (path.endsWith("cas-1")) "biz-1" else "biz-2"
                        MockResponse().setResponseCode(200).setBody("""{"status":true,"code":200,"data":{"token":"$tok"}}""")
                    }
                    path == "/jsq/static/frontApi/res/buildingFloorDate" -> {
                        metaCalls++
                        if (request.getHeader("token") == "biz-1") {
                            MockResponse().setResponseCode(200).setBody("""{"status":false,"code":"20003","message":"token expired"}""")
                        } else {
                            MockResponse().setResponseCode(200).setBody("""{"status":true,"code":200,"data":{"buildings":[{"id":"b1"}],"dates":["2026-12-04"]}}""")
                        }
                    }
                    path.startsWith("/jsq/static/frontApi/res/findRoomDuration/b1/") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"status":true,"code":200,"data":{"pageList":[{"seatTotal":500,"seatFree":380,"seatLock":0}]}}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val summary = librarySeatClient.todaySeatSummary()
        assertNotNull(summary)
        assertEquals(120, summary!!.usedSeats)
        assertEquals(500, summary.totalSeats)
        assertEquals(2, authCount)
        assertEquals(2, metaCalls)
    }

    private fun expectedHmac(plainKey: String, requestId: String, requestDate: String): String {
        val payload = "seat::$requestId::$requestDate::POST"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(plainKey.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(payload.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    @Test
    fun `classroomClient retries login on UN_AUTH and parses calendar`() = runTest {
        // 1. ensureLogin
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 2. buildings 返回 UN_AUTH
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"e":"UN_AUTH","m":"need login"}"""))
        // 3. 强刷 ensureLogin
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 4. buildings 成功
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"e":"OK","d":{"data":[{"id":"11","name":"教室借用（一教）"}]}}""",
            ),
        )

        val buildings = classroomClient.buildings()
        assertEquals(1, buildings.size)
        assertEquals("11", buildings[0].id)
        assertEquals("一教", buildings[0].name)
    }
}
