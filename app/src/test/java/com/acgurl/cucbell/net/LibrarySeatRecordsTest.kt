package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.LibraryNormalizer
import kotlinx.coroutines.test.runTest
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
import java.util.concurrent.atomic.AtomicInteger

class LibrarySeatRecordsTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private lateinit var server: MockWebServer
    private lateinit var cookieStore: CookieStore
    private lateinit var seatClient: LibrarySeatClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        cookieStore = CookieStore(MemoryPersistence())
        val readOnlyJar = object : CookieJar {
            override fun loadForRequest(url: HttpUrl): List<Cookie> = cookieStore.loadForRequest(url)
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
        }
        val businessClient = UpstreamHttp.newClient(cookieStore, followRedirects = true)
        val origin = server.url("").toString().trimEnd('/')
        seatClient = LibrarySeatClient(businessClient, cookieStore = cookieStore, origin = origin)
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
                path == "/jsq/static/public/cg/getSysSet/PC" -> MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """{"status":true,"code":200,"data":{"hmac":0,""" +
                            """"vueConfig":{"CASSSERVICE":"$origin/rem","VUESERVICE":"$origin/jsq-v"}}}""",
                    )
                path.startsWith("/rem/static/sso/login") -> MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", "$origin/jsq-v/?token=cas-1")
                path.startsWith("/jsq-v/") -> MockResponse().setResponseCode(200).setBody("<html>ok</html>")
                path == "/jsq/static/public/auth/cas/cas-1" -> MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"status":true,"code":200,"data":{"token":"biz-1"}}""")
                path.startsWith("/jsq/static/frontApi/user/") -> records(path)
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    @Test
    fun `records parses current recent history and breach in one authenticated round`() = runTest {
        server.dispatcher = authDispatcher { path ->
            when (path) {
                "/jsq/static/frontApi/user/currentUseMake" -> MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {"status":true,"code":200,"data":{
                          "id":"r1","receipt":"NO-1","location":"二层阅览区","seatLabel":"A-12",
                          "makeDateStr":"2026-12-06","makeBeginStr":"08:00","makeEndStr":"12:00",
                          "actualStr":"08:05_11:50","awayRange":"10:00-10:20","status":"CHECK_IN"
                        }}
                        """.trimIndent(),
                    )
                "/jsq/static/frontApi/user/lastMake" -> MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {"status":true,"code":200,"data":[
                          {"id":"r2","location":"三层阅览区","seatLabel":"B-03","makeDateStr":"2026-12-05",
                           "makeBeginStr":"13:00","makeEndStr":"17:00","status":"STOP"}
                        ]}
                        """.trimIndent(),
                    )
                "/jsq/static/frontApi/user/history/1/10" -> MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {"status":true,"code":200,"data":{"count":23,"list":[
                          {"id":"r3","location":"二层阅览区","seatLabel":"A-01","makeDateStr":"2026-12-04",
                           "makeBeginStr":"08:00","makeEndStr":"12:00","status":"LEAVE_EARLY"}
                        ]}}
                        """.trimIndent(),
                    )
                "/jsq/static/frontApi/user/breach/1/10" -> MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {"status":true,"code":200,"data":{"count":1,"list":[
                          {"id":"b1","location":"三层阅览区","seatLabel":"B-07","makeDateStr":"2026-12-03",
                           "makeBeginStr":"08:00","makeEndStr":"12:00","status":"MISS",
                           "breachReason":"未签到","isExpire":true}
                        ]}}
                        """.trimIndent(),
                    )
                else -> MockResponse().setResponseCode(404)
            }
        }

        val records = seatClient.records(page = 1, pageSize = 10)

        assertTrue(records.sectionErrors.isEmpty())
        val current = records.current
        assertNotNull(current)
        assertEquals("r1", current!!.id)
        assertEquals("NO-1", current.receipt)
        assertEquals("二层阅览区", current.location)
        assertEquals("A-12", current.seatLabel)
        assertEquals("2026-12-06", current.date)
        assertEquals("08:00~12:00", current.timeRange)
        assertEquals("08:05~11:50", current.actualRange)
        assertEquals("10:00-10:20", current.awayRange)
        assertEquals("CHECK_IN", current.status)
        assertEquals("履约中", current.statusLabel)

        assertEquals(1, records.recent.size)
        assertEquals("已结束", records.recent[0].statusLabel)

        val history = records.history
        assertNotNull(history)
        assertEquals(23, history!!.total)
        assertEquals(1, history.page)
        assertEquals(10, history.pageSize)
        assertEquals("早退", history.items[0].statusLabel)

        val breach = records.breach
        assertNotNull(breach)
        assertEquals(1, breach!!.total)
        assertEquals("未签到", breach.items[0].reason)
        assertEquals(true, breach.items[0].expired)
    }

    @Test
    fun `records treats empty current reservation as null without error`() = runTest {
        server.dispatcher = authDispatcher { path ->
            when (path) {
                "/jsq/static/frontApi/user/currentUseMake" -> MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"status":true,"code":200,"data":null}""")
                "/jsq/static/frontApi/user/lastMake" -> MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"status":true,"code":200,"data":[]}""")
                "/jsq/static/frontApi/user/history/1/10" -> MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"status":true,"code":200,"data":{"count":0,"list":[]}}""")
                "/jsq/static/frontApi/user/breach/1/10" -> MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"status":true,"code":200,"data":{"count":0,"list":[]}}""")
                else -> MockResponse().setResponseCode(404)
            }
        }

        val records = seatClient.records()

        assertNull(records.current)
        assertTrue(records.recent.isEmpty())
        assertEquals(0, records.history?.total)
        assertTrue(records.history?.items.orEmpty().isEmpty())
        assertEquals(0, records.breach?.total)
        assertTrue(records.sectionErrors.isEmpty())
    }

    @Test
    fun `records keeps other sections when one section fails with upstream error`() = runTest {
        server.dispatcher = authDispatcher { path ->
            when (path) {
                "/jsq/static/frontApi/user/currentUseMake" -> MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"status":false,"code":500,"message":"预约服务繁忙"}""")
                "/jsq/static/frontApi/user/lastMake" -> MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"status":true,"code":200,"data":[]}""")
                "/jsq/static/frontApi/user/history/2/5" -> MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """{"status":true,"code":200,"data":{"count":12,"list":[{"id":"r9","status":"STOP"}]}}""",
                    )
                "/jsq/static/frontApi/user/breach/2/5" -> MockResponse()
                    .setResponseCode(500)
                    .setBody("boom")
                else -> MockResponse().setResponseCode(404)
            }
        }

        val records = seatClient.records(page = 2, pageSize = 5)

        assertNull(records.current)
        assertEquals(2, records.sectionErrors.size)
        assertTrue(records.sectionErrors.any { it.startsWith("当前座位预约：") && it.contains("预约服务繁忙") })
        assertTrue(records.sectionErrors.any { it.startsWith("座位违约记录：") })
        assertNull(records.breach)
        assertEquals(12, records.history?.total)
        assertEquals(2, records.history?.page)
        assertEquals(5, records.history?.pageSize)
    }

    @Test
    fun `records throws session expired when token is rejected after reauth`() = runTest {
        val authHits = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val origin = server.url("").toString().trimEnd('/')
                return when {
                    path == "/jsq/static/public/cg/getSysSet/PC" -> MockResponse()
                        .setResponseCode(200)
                        .setBody(
                            """{"status":true,"code":200,"data":{"hmac":0,""" +
                                """"vueConfig":{"CASSSERVICE":"$origin/rem","VUESERVICE":"$origin/jsq-v"}}}""",
                        )
                    path.startsWith("/rem/static/sso/login") -> MockResponse()
                        .setResponseCode(302)
                        .addHeader("Location", "$origin/jsq-v/?token=cas-1")
                    path.startsWith("/jsq-v/") -> MockResponse().setResponseCode(200).setBody("<html>ok</html>")
                    path == "/jsq/static/public/auth/cas/cas-1" -> {
                        authHits.incrementAndGet()
                        MockResponse()
                            .setResponseCode(200)
                            .setBody("""{"status":true,"code":200,"data":{"token":"biz-$authHits"}}""")
                    }
                    path.startsWith("/jsq/static/frontApi/user/") -> MockResponse()
                        .setResponseCode(401)
                        .setBody("""{"status":false,"code":"20003","message":"登录失效"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val err = runCatching { seatClient.records() }.exceptionOrNull()
        assertTrue(err is UpstreamException.SessionExpired)
    }

    @Test
    fun `normalizer maps all seat status enums and falls back to raw value`() {
        val expected = mapOf(
            "CHECK_IN" to "履约中",
            "LEAVE_EARLY" to "早退",
            "AWAY" to "暂离",
            "RESERVE" to "预约",
            "STOP" to "已结束",
            "MISS" to "失约",
            "CANCEL" to "已取消",
            "NO_STOP" to "未签退",
        )
        expected.forEach { (raw, label) ->
            assertEquals(label, LibraryNormalizer.seatStatusLabel(raw))
        }
        assertEquals("NEW_STATUS", LibraryNormalizer.seatStatusLabel("NEW_STATUS"))
        assertNull(LibraryNormalizer.seatStatusLabel(null))
        assertNull(LibraryNormalizer.seatStatusLabel("  "))
        assertNull(LibraryNormalizer.parseSeatRecord(null))
    }
}
