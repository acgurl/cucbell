package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.IdentityQrNormalizerTest
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class SubsiteCasAutoRenewalTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private lateinit var server: MockWebServer
    private lateinit var cookieStore: CookieStore
    private lateinit var origin: String
    private lateinit var bkjwClient: BkjwClient
    private lateinit var lmsClient: LmsClient
    private lateinit var portalClient: PortalClient
    private lateinit var classroomClient: ClassroomClient
    private lateinit var qrClient: IdentityQrCodeClient
    private lateinit var inetClient: InetClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        origin = server.url("").toString().trimEnd('/')
        cookieStore = CookieStore(MemoryPersistence())
        val http = UpstreamHttp.newClient(cookieStore, followRedirects = true)
        bkjwClient = BkjwClient(http, cookieStore = cookieStore, origin = origin, ssoOrigin = origin)
        lmsClient = LmsClient(http, cookieStore = cookieStore, origin = origin)
        portalClient = PortalClient(http, cookieStore = cookieStore, origin = origin, ssoOrigin = origin)
        classroomClient = ClassroomClient(http, cookieStore = cookieStore, origin = "$origin/reservation")
        qrClient = IdentityQrCodeClient(http, ssoOrigin = origin)
        inetClient = InetClient(http, cookieStore = cookieStore, origin = origin)
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun `bkjwClient clears stale bkjw cookies while preserving CASTGC, renews via CAS, and retries POST`() = runTest {
        val host = server.hostName
        cookieStore.importFromWebViewHeader("CASTGC=TGT-valid-123", CookieStore.SSO_HOST)
        cookieStore.importFromWebViewHeader("_WEU=expired_weu", host)

        // 1. POST dqxnxq -> 401
        server.enqueue(MockResponse().setResponseCode(401))
        // 2. CAS renew GET /authserver/login?service=... -> 302 to shell?ticket=... -> 200 shell with fresh _WEU
        server.enqueue(
            MockResponse().setResponseCode(302)
                .addHeader("Location", "/dtjwapp/sys/wdkb/*default/index.do?ticket=ST-1"),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .addHeader("Set-Cookie", "_WEU=fresh_weu; Path=/dtjwapp/")
                .setBody("""<html><script>var XH = "202600000001";</script></html>"""),
        )
        // 3. Retry POST dqxnxq -> 200
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":"0","datas":{"dqxnxq":{"rows":[{"DM":"2026-2027-1","MC":"2026-2027学年 秋季学期"}]}}}""",
            ),
        )

        val term = bkjwClient.currentTerm()
        assertEquals("2026-2027-1", term.DM)
        assertTrue(cookieStore.hasSsoToken())

        repeat(3) { server.takeRequest() }
        val retryReq = server.takeRequest()
        val cookieHeader = retryReq.getHeader("Cookie").orEmpty()
        assertTrue(cookieHeader.contains("_WEU=fresh_weu"))
        assertFalse(cookieHeader.contains("expired_weu"))
    }

    @Test
    fun `bkjwClient renews on loginURL JSON and handles 403 role init after CAS renewal`() = runTest {
        cookieStore.importFromWebViewHeader("CASTGC=TGT-valid-123", CookieStore.SSO_HOST)

        // 1. POST dqxnxq -> loginURL envelope
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"loginURL":"$origin/authserver/login"}"""),
        )
        // 2. CAS renew -> 302 to shell -> 200 shell with APPID
        server.enqueue(
            MockResponse().setResponseCode(302)
                .addHeader("Location", "/dtjwapp/sys/wdkb/*default/index.do?ticket=ST-2"),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""<html><script>var cfg = { APPID: "4770397", XH: "202600000001" };</script></html>"""),
        )
        // 3. Retry POST -> 403 triggers role init
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""<html><script>var cfg = { APPID: "4770397" };</script></html>"""),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"HEADER":{"dropMenu":[{"id":"role_1","active":true}]}}"""),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true}"""))
        // 4. Final retry POST -> 200
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":"0","datas":{"dqxnxq":{"rows":[{"DM":"2026-2027-1","MC":"秋季学期"}]}}}""",
            ),
        )

        val term = bkjwClient.currentTerm()
        assertEquals("2026-2027-1", term.DM)
    }

    @Test
    fun `bkjwClient replays POST when 302 through authserver login downgrades POST to GET`() = runTest {
        cookieStore.importFromWebViewHeader("CASTGC=TGT-valid-123", CookieStore.SSO_HOST)

        // 1. POST dqxnxq -> 302 to /authserver/login?service=... -> 200 non-login HTML (POST downgraded to GET)
        server.enqueue(
            MockResponse().setResponseCode(302)
                .addHeader("Location", "/authserver/login?service=https%3A%2F%2Fbkjw.cuc.edu.cn%2F"),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .addHeader("Set-Cookie", "_WEU=from_redirect; Path=/dtjwapp/")
                .setBody("<html><body>Redirected Portal Shell</body></html>"),
        )
        // 2. Replay POST dqxnxq -> 200 JSON
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":"0","datas":{"dqxnxq":{"rows":[{"DM":"2026-2027-1","MC":"秋季学期"}]}}}""",
            ),
        )

        val term = bkjwClient.currentTerm()
        assertEquals("2026-2027-1", term.DM)
        assertEquals(3, server.requestCount)
    }

    @Test(expected = UpstreamException.SessionExpired::class)
    fun `bkjwClient throws SessionExpired when CASTGC itself is expired`() = runTest {
        cookieStore.importFromWebViewHeader("CASTGC=TGT-expired", CookieStore.SSO_HOST)

        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""<html><title>统一身份认证</title><input id="pwdEncryptSalt" value="salt"/></html>"""),
        )

        bkjwClient.currentTerm()
    }

    @Test
    fun `lmsClient clears stale domain cookies on 401 while keeping CASTGC and retries`() = runTest {
        val host = server.hostName
        cookieStore.importFromWebViewHeader("CASTGC=TGT-valid-123", CookieStore.SSO_HOST)
        cookieStore.importFromWebViewHeader("LMS_SESS=old_lms", host)

        // 1. initial ensureLogin
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/user/index"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 2. /api/todos -> 401
        server.enqueue(MockResponse().setResponseCode(401))
        // 3. ensureLogin(force=true) sets fresh cookie
        server.enqueue(
            MockResponse().setResponseCode(302)
                .addHeader("Location", "/user/index")
                .addHeader("Set-Cookie", "LMS_SESS=fresh_lms; Path=/"),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 4. retry /api/todos
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"todo_list":[{"id":1,"title":"测试待办"}]}"""),
        )

        val todos = lmsClient.todos()
        assertEquals(1, todos.todoList?.size)
        assertTrue(cookieStore.hasSsoToken())

        repeat(5) { server.takeRequest() }
        val retryReq = server.takeRequest()
        val cookieHeader = retryReq.getHeader("Cookie").orEmpty()
        assertTrue(cookieHeader.contains("LMS_SESS=fresh_lms"))
        assertFalse(cookieHeader.contains("old_lms"))
    }

    @Test
    fun `portalClient clears stale portal cookies on Unauthorized while keeping CASTGC and retries`() = runTest {
        val host = server.hostName
        cookieStore.importFromWebViewHeader("CASTGC=TGT-valid-123", CookieStore.SSO_HOST)
        cookieStore.importFromWebViewHeader("PORTAL_SESS=stale_portal", host)

        // 1. ensureLogin -> /getLoginUser
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"errcode":"0","data":{"userAccount":"202600000001"}}"""),
        )
        // 2. getNoticeListByColumnId -> 401
        server.enqueue(MockResponse().setResponseCode(401))
        // 3. ensureLogin(force=true) -> CAS login + /getLoginUser
        server.enqueue(
            MockResponse().setResponseCode(200)
                .addHeader("Set-Cookie", "PORTAL_SESS=fresh_portal; Path=/")
                .setBody("<html>portal</html>"),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"errcode":"0","data":{"userAccount":"202600000001"}}"""),
        )
        // 4. Retry getNoticeListByColumnId -> 200
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"code":"0","totalCount":1,"totalPage":1,"data":[{"GGDM":"N1","GGBT":"通知"}]}"""),
        )

        val page = portalClient.notices()
        assertEquals(1, page.total)
        assertTrue(cookieStore.hasSsoToken())
        repeat(4) { server.takeRequest() }
        val retryReq = server.takeRequest()
        val cookieHeader = retryReq.getHeader("Cookie").orEmpty()
        assertTrue(cookieHeader.contains("PORTAL_SESS=fresh_portal"))
        assertFalse(cookieHeader.contains("stale_portal"))
    }

    @Test
    fun `classroomClient clears stale cookies on UN_AUTH while keeping CASTGC and retries`() = runTest {
        val host = server.hostName
        cookieStore.importFromWebViewHeader("CASTGC=TGT-valid-123", CookieStore.SSO_HOST)
        cookieStore.importFromWebViewHeader("WF_SESS=stale_wf", host)

        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"e":"UN_AUTH"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200)
                .addHeader("Set-Cookie", "WF_SESS=fresh_wf; Path=/")
                .setBody("<html>ok</html>"),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"e":"OK","d":{"data":[{"base":{"id":1001,"name":"教室借用（一教）"}}]}}"""),
        )

        val buildings = classroomClient.buildings()
        assertEquals(1, buildings.size)
        assertTrue(cookieStore.hasSsoToken())
        repeat(3) { server.takeRequest() }
        val retryReq = server.takeRequest()
        val cookieHeader = retryReq.getHeader("Cookie").orEmpty()
        assertTrue(cookieHeader.contains("WF_SESS=fresh_wf"))
        assertFalse(cookieHeader.contains("stale_wf"))
    }

    @Test
    fun `identityQrCodeClient recovers from 401 via CAS authserver login without deleting CASTGC`() = runTest {
        cookieStore.importFromWebViewHeader("CASTGC=TGT-valid-123", CookieStore.SSO_HOST)

        // 1. fetchPage -> 401
        server.enqueue(MockResponse().setResponseCode(401))
        // 2. CAS /authserver/login?service=... -> 302 to getExIdentityQrCode.do?ticket=... -> 200 HTML
        server.enqueue(
            MockResponse().setResponseCode(302)
                .addHeader("Location", "${IdentityQrCodeClient.PAGE_PATH}?ticket=ST-3"),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(IdentityQrNormalizerTest.SAMPLE_HTML))
        // 3. fetchPhoto -> 200
        val b64 = java.util.Base64.getEncoder().encodeToString("png-ok".toByteArray())
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"errcode":"0","validTime":15,"qrCodeImageBase64":"data:image/png;base64,$b64"}""",
            ),
        )

        val qr = qrClient.loadQrCode()
        assertEquals(b64, qr.photo.base64)
        assertTrue(cookieStore.hasSsoToken())
    }

    @Test
    fun `inetClient clears stale wengine gateway cookie and retries when CASTGC is valid`() = runTest {
        cookieStore.importFromWebViewHeader("CASTGC=TGT-valid-123", CookieStore.SSO_HOST)
        cookieStore.importFromWebViewHeader("wengine_vpn_ticket=stale_vpn", "ng1.cuc.edu.cn")

        // 1. GET /home -> redirected to /wengine-auth/login
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/wengine-auth/login"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>gateway</html>"))
        // 2. Gateway renew probe GET /home -> succeeds with fresh gateway cookie
        server.enqueue(
            MockResponse().setResponseCode(200)
                .addHeader("Set-Cookie", "wengine_vpn_ticket=fresh_vpn; Domain=ng1.cuc.edu.cn; Path=/")
                .setBody("<html>gateway ok</html>"),
        )
        // 3. Retry GET /home -> 200 traffic page
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """<div class="query-user"><li class="list-group-item"><label>总可用流量：</label>25.00 GB</li></div>""",
            ),
        )

        val home = inetClient.home()
        assertEquals("25.00 GB", home.account.availableTraffic)
        assertTrue(cookieStore.hasSsoToken())
    }

    @Test
    fun `inetClient still throws SessionExpired when wengine gateway fails after renewal`() = runTest {
        cookieStore.importFromWebViewHeader("CASTGC=TGT-expired", CookieStore.SSO_HOST)

        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/wengine-auth/login"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>gateway</html>"))
        // Renewal attempt still lands on /wengine-auth/login
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/wengine-auth/login"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>gateway</html>"))

        try {
            inetClient.home()
            fail("Expected SessionExpired")
        } catch (expected: UpstreamException.SessionExpired) {
            assertTrue(expected.message.orEmpty().contains("统一认证"))
        }
    }
}
