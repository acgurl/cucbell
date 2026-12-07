package com.acgurl.cucbell.net

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Base64

class ActivityClientTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private lateinit var server: MockWebServer
    private lateinit var client: ActivityClient
    private lateinit var origin: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        origin = server.url("").toString().trimEnd('/')
        val cookieStore = CookieStore(MemoryPersistence())
        val http = UpstreamHttp.newClient(cookieStore, followRedirects = true)
        client = ActivityClient(http, cookieStore, origin = origin, ssoOrigin = origin)
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun `acquires JWT through CAS and sends JWT authorization header`() = runTest {
        val access = jwt(nowSeconds() + 3600)
        val refresh = jwt(nowSeconds() + 86400)
        enqueueCasExchange(access, refresh)
        server.enqueue(MockResponse().setBody(homeJson()))

        val home = client.home()

        assertEquals(3, home.stats.totalActivities)
        assertEquals(1, home.featured.size)
        assertEquals("讲座", home.categories.first().name)

        val casRequest = server.takeRequest()
        assertTrue(casRequest.path.orEmpty().startsWith("/authserver/login?service="))
        val exchangeRequest = server.takeRequest()
        assertEquals("/api/system/cas/login/", exchangeRequest.path)
        assertTrue(exchangeRequest.body.readUtf8().contains("ST-1"))
        val homeRequest = server.takeRequest()
        assertEquals("/api/activity/portal/home/", homeRequest.path)
        assertEquals("JWT $access", homeRequest.getHeader("Authorization"))
    }

    @Test
    fun `renews access token once after 401 and retries the request`() = runTest {
        val accessA = jwt(nowSeconds() + 3600)
        val accessB = jwt(nowSeconds() + 7200)
        val refresh = jwt(nowSeconds() + 86400)
        enqueueCasExchange(accessA, refresh)
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(
            MockResponse().setBody(
                """{"access":"$accessB","refresh":"$refresh"}""",
            ),
        )
        server.enqueue(MockResponse().setBody(homeJson()))

        val home = client.home()

        assertEquals(3, home.stats.totalActivities)
        // CAS、换票、首次 home、refresh、重试 home
        server.takeRequest()
        server.takeRequest()
        server.takeRequest()
        val refreshRequest = server.takeRequest()
        assertEquals("/api/token/refresh/", refreshRequest.path)
        assertTrue(refreshRequest.body.readUtf8().contains(refresh))
        val retry = server.takeRequest()
        assertEquals("JWT $accessB", retry.getHeader("Authorization"))
    }

    @Test
    fun `maps expired CAS session to SessionExpired`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """<html><form action="/authserver/login"><input id="pwdEncryptSalt" value="123"></form></html>""",
            ),
        )

        try {
            client.home()
            fail("expected SessionExpired")
        } catch (expected: UpstreamException.SessionExpired) {
            assertTrue(expected.message.orEmpty().contains("统一认证"))
        }
    }

    @Test
    fun `list request carries page, search and category parameters`() = runTest {
        val access = jwt(nowSeconds() + 3600)
        enqueueCasExchange(access, jwt(nowSeconds() + 86400))
        server.enqueue(
            MockResponse().setBody(
                """{"code":2000,"total":1,"data":[{"id":53,"title":"志愿","start_time":"2026-12-08T09:00:00"}]}""",
            ),
        )

        val page = client.activities(page = 2, pageSize = 10, search = "志愿", categoryId = 4)

        assertEquals(1, page.total)
        assertEquals(53L, page.items.first().id)
        server.takeRequest()
        server.takeRequest()
        val listRequest = server.takeRequest()
        val url = listRequest.requestUrl!!
        assertEquals("/api/activity/portal/", url.encodedPath)
        assertEquals("2", url.queryParameter("page"))
        assertEquals("10", url.queryParameter("limit"))
        assertEquals("志愿", url.queryParameter("search"))
        assertEquals("4", url.queryParameter("category"))
    }

    private fun enqueueCasExchange(access: String, refresh: String) {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "$origin/login?ticket=ST-1"),
        )
        server.enqueue(
            MockResponse().setBody(
                """{"code":2000,"data":{"access":"$access","refresh":"$refresh"}}""",
            ),
        )
    }

    private fun homeJson(): String =
        """
        {
          "code": 2000,
          "data": {
            "stats": {"total_activities": 3, "my_registrations": 1},
            "featured": [{"id": 53, "title": "志愿", "category": 4, "category_name": "志愿服务"}],
            "upcoming": [],
            "ongoing": [],
            "categories": [{"id": 4, "name": "讲座", "code": "lecture"}]
          }
        }
        """.trimIndent()

    private fun nowSeconds(): Long = System.currentTimeMillis() / 1000

    private fun jwt(expSeconds: Long): String {
        fun encode(value: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray())
        return encode("""{"alg":"none","typ":"JWT"}""") +
            "." + encode("""{"exp":$expSeconds}""") +
            ".signature"
    }
}