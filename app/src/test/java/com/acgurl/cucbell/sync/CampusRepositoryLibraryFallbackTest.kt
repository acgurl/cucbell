package com.acgurl.cucbell.sync

import com.acgurl.cucbell.net.CardClient
import com.acgurl.cucbell.net.ClassroomClient
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.IdentityQrCodeClient
import com.acgurl.cucbell.net.InetClient
import com.acgurl.cucbell.net.InetCredentialStore
import com.acgurl.cucbell.net.LibraryClient
import com.acgurl.cucbell.net.LibrarySeatClient
import com.acgurl.cucbell.net.PortalClient
import com.acgurl.cucbell.net.UpstreamHttp
import com.acgurl.cucbell.parsing.LibraryRatio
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class CampusRepositoryLibraryFallbackTest {

    private class MemoryCookiePersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private class MemoryCampusPersistence : CampusRepository.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private class MemoryCredentialPersistence : InetCredentialStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(value: String?) { saved = value }
    }

    private class TestCipher : InetCredentialStore.CipherProvider {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext
        override fun decrypt(ciphertext: ByteArray): ByteArray = ciphertext
    }

    private lateinit var server: MockWebServer
    private lateinit var cookieStore: CookieStore
    private lateinit var repo: CampusRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        cookieStore = CookieStore(MemoryCookiePersistence())
        val readOnlyJar = object : CookieJar {
            override fun loadForRequest(url: HttpUrl): List<Cookie> = cookieStore.loadForRequest(url)
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
        }
        val businessClient = UpstreamHttp.newClient(cookieStore, followRedirects = true)
        val noSaveClient = UpstreamHttp.newClient(readOnlyJar, followRedirects = true)
        val origin = server.url("").toString().trimEnd('/')

        repo = CampusRepository(
            persistence = MemoryCampusPersistence(),
            cookieStore = cookieStore,
            inetCredentialStore = InetCredentialStore(MemoryCredentialPersistence(), TestCipher()),
            cardClient = CardClient(businessClient, noSaveClient, cookieStore, "$origin/servicehall"),
            inetClient = InetClient(businessClient, cookieStore, origin),
            portalClient = PortalClient(businessClient, cookieStore = cookieStore, origin = origin, ssoOrigin = origin),
            identityQrCodeClient = IdentityQrCodeClient(businessClient, origin),
            libraryClient = LibraryClient(UpstreamHttp.newClient(CookieJar.NO_COOKIES, true), origin),
            classroomClient = ClassroomClient(businessClient, cookieStore = cookieStore, origin = origin),
            librarySeatClient = LibrarySeatClient(businessClient, cookieStore = cookieStore, origin = origin),
        )
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun `falls back to wxlib seat areas when upstream occupancy is 0_0 and CAS exists`() = runTest {
        val origin = server.url("").toString().trimEnd('/')
        cookieStore.importFromWebViewHeader("CASTGC=tgc-ok", "sso.cuc.edu.cn")

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains(LibraryClient.ENGINE_OCCUPANCY) -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"datas":{"datas":[{"1":{"value":"0/0"}}]}}}""")
                    path.contains(LibraryClient.ENGINE_SEATS) -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"datas":{"datas":[{"1":{"value":"123/3028"}}]}}}""")
                    path.contains("/app/zcwlw/avg-temperature") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"results":[{"fields":[{"key":"平均温度","value":"24.2"}]}]}}""")
                    path == "/jsq/static/public/cg/getSysSet/PC" -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"status":true,"code":200,"data":{"hmac":0,"vueConfig":{"CASSSERVICE":"$origin/rem","VUESERVICE":"$origin/jsq-v"}}}""")
                    path.startsWith("/rem/static/sso/login") -> MockResponse()
                        .setResponseCode(302)
                        .addHeader("Location", "$origin/jsq-v/?token=cas-1")
                    path.startsWith("/jsq-v/") -> MockResponse().setResponseCode(200).setBody("<html>ok</html>")
                    path == "/jsq/static/public/auth/cas/cas-1" -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"status":true,"code":200,"data":{"token":"biz-1"}}""")
                    path == "/jsq/static/frontApi/res/buildingFloorDate" -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"status":true,"code":200,"data":{"buildings":[{"id":"b1"}],"dates":["2026-12-04"]}}""")
                    path.startsWith("/jsq/static/frontApi/res/findRoomDuration/b1/") -> MockResponse()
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
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val overview = repo.refreshLibraryOverview()
        assertEquals(LibraryRatio(420, 3000), overview.occupancy)
        assertEquals(LibraryRatio(420, 3000), overview.seats)
        assertTrue(overview.occupancyEstimatedFromSeats)
        assertEquals("24.2", overview.avgTemperature)
        assertEquals(overview, repo.snapshot.value.libraryOverview)
    }

    @Test
    fun `falls back to ilib ENGINE_SEATS when wxlib fails`() = runTest {
        cookieStore.importFromWebViewHeader("CASTGC=tgc-ok", "sso.cuc.edu.cn")

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains(LibraryClient.ENGINE_OCCUPANCY) -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"datas":{"datas":[{"1":{"value":"0/0"}}]}}}""")
                    path.contains(LibraryClient.ENGINE_SEATS) -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"datas":{"datas":[{"1":{"value":"123/3028"}}]}}}""")
                    path.contains("/app/zcwlw/avg-temperature") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"results":[{"fields":[{"key":"平均温度","value":"23.9"}]}]}}""")
                    path.startsWith("/jsq/") -> MockResponse().setResponseCode(500)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val overview = repo.refreshLibraryOverview()
        assertEquals(LibraryRatio(123, 3028), overview.occupancy)
        assertEquals(LibraryRatio(123, 3028), overview.seats)
        assertTrue(overview.occupancyEstimatedFromSeats)
        assertFalse(repo.snapshot.value.casNeedsRenew)
    }

    @Test
    fun `keeps real upstream occupancy and skips wxlib when non-zero`() = runTest {
        cookieStore.importFromWebViewHeader("CASTGC=tgc-ok", "sso.cuc.edu.cn")
        val wxlibHits = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path.startsWith("/jsq/")) {
                    wxlibHits.incrementAndGet()
                }
                return when {
                    path.contains(LibraryClient.ENGINE_OCCUPANCY) -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"datas":{"datas":[{"1":{"value":"600/2400"}}]}}}""")
                    path.contains(LibraryClient.ENGINE_SEATS) -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"datas":{"datas":[{"1":{"value":"123/3028"}}]}}}""")
                    path.contains("/app/zcwlw/avg-temperature") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":1,"data":{"results":[{"fields":[{"key":"平均温度","value":"24.0"}]}]}}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val overview = repo.refreshLibraryOverview()
        assertEquals(LibraryRatio(600, 2400), overview.occupancy)
        assertEquals(LibraryRatio(123, 3028), overview.seats)
        assertFalse(overview.occupancyEstimatedFromSeats)
        assertEquals(0, wxlibHits.get())
    }
}
