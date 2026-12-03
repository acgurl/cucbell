package com.acgurl.cucbell.net

import kotlinx.coroutines.test.runTest
import okhttp3.CookieJar
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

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
        assertEquals("22.8", overview.avgTemperature)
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
