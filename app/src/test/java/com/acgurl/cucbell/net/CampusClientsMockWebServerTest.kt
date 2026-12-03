package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.CardTradeType
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64

class CampusClientsMockWebServerTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private lateinit var server: MockWebServer
    private lateinit var cookieStore: CookieStore
    private lateinit var cardClient: CardClient
    private lateinit var inetClient: InetClient
    private lateinit var portalClient: PortalClient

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
        val noSaveClient = UpstreamHttp.newClient(readOnlyJar, followRedirects = true)
        val origin = server.url("").toString().trimEnd('/')
        cardClient = CardClient(
            client = businessClient,
            noSaveCookieClient = noSaveClient,
            cookieStore = cookieStore,
            baseUrl = "$origin/servicehall",
        )
        inetClient = InetClient(
            client = businessClient,
            cookieStore = cookieStore,
            origin = origin,
        )
        portalClient = PortalClient(
            client = businessClient,
            origin = origin,
            ssoOrigin = origin,
        )
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun `cardClient bootstraps openid idserial and publicKey without saving index cookies and decrypts account`() = runTest {
        val host = server.hostName
        cookieStore.importFromWebViewHeader("CARD_SESS=logged_in_sess", host)

        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val pubBase64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)

        // 1. /casClient/login -> 带出 openid
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""<html><input id="openid" value="oid-123" /></html>"""),
        )
        // 2. /ykt/myaccount?code=5 -> 带出 idserial
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""<html><input name="idserial" value="202600000001" /></html>"""),
        )
        // 3. /home/openHomePage
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 4. /ykt/query?code=5 -> tradetype
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""<html><select id="tradetype"><option value="1">消费流水</option></select></html>"""),
        )
        // 5. /index 兜底公钥（返回匿名 Set-Cookie，必须丢弃）
        server.enqueue(
            MockResponse().setResponseCode(200)
                .addHeader("Set-Cookie", "CARD_SESS=anon_overwrite; Path=/")
                .setBody("""<html><script>var rasPublicKey="$pubBase64";</script></html>"""),
        )
        // 6. account POST -> 返回 AES 信封加密响应
        val responseKey = "CardRespAesKey16"
        val inner = """{"success":true,"resultData":{"accountinfo":{"balance":5678,"accstatus":"1","cardUserinfo":{"username":"测试同学"}},"cardinfos":[]}}"""
        val cipherB64 = CampusCrypto.aesEcbEncryptBase64(inner, responseKey)
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"data":"$responseKey$cipherB64"}"""),
        )

        val account = cardClient.account()
        assertEquals(56.78, account.balance, 0.001)
        assertEquals("正常", account.status.label)

        // 验证 /index 的匿名 Set-Cookie 没有覆盖原有 CARD_SESS
        repeat(4) { server.takeRequest() }
        val indexReq = server.takeRequest()
        assertTrue(indexReq.getHeader("Cookie").orEmpty().contains("CARD_SESS=logged_in_sess"))
        val postReq = server.takeRequest()
        assertTrue(postReq.getHeader("Cookie").orEmpty().contains("CARD_SESS=logged_in_sess"))
        assertTrue(!postReq.getHeader("Cookie").orEmpty().contains("anon_overwrite"))
    }

    @Test
    fun `cardClient transactions uses 0-based pageNumber`() = runTest {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val pubBase64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """<html><input id="openid" value="oid-1"/><input id="idserial" value="202600000001"/><script>var publicKey="$pubBase64";</script></html>""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""<html><select id="tradetype"><option value="1">消费流水</option></select></html>"""),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"success":true,"resultData":{"total":1,"rows":[{"mername":"二食堂","txname":"消费","txamt":-800,"balance":4200,"txdate":"2026-12-03 11:30:00"}]}}""",
            ),
        )

        val page = cardClient.transactions(
            from = "2026-12-01",
            to = "2026-12-03",
            type = CardTradeType.CONSUMPTION,
            page = 2,
            pageSize = 20,
        )
        assertEquals(2, page.page)
        assertEquals(1, page.items.size)
        assertEquals(-8.0, page.items[0].amount, 0.001)

        server.takeRequest()
        server.takeRequest()
        val txReq = server.takeRequest()
        val bodyJson = Json.parseToJsonElement(txReq.body.readUtf8()).jsonObject
        // page=2 -> 0-based pageNumber=1
        assertEquals("1", bodyJson["pageNumber"]?.jsonPrimitive?.content)
        assertEquals("1", bodyJson["tradetype"]?.jsonPrimitive?.content)
    }

    @Test
    fun `inetClient native login flow and home query`() = runTest {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val pubBase64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)

        // 1. GET /
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """<html><head><meta name="csrf-token" content="csrf-abc"/></head><body><input id="public" value="$pubBase64"/><img id="loginform-verifycode-image" src="/site/captcha"/></body></html>""",
            ),
        )
        // 2. GET /site/captcha
        server.enqueue(MockResponse().setResponseCode(200).setBody("PNG_BYTES"))
        val challenge = inetClient.startLoginChallenge()
        assertEquals("csrf-abc", challenge.csrfToken)

        // 3. POST /site/validate-user
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"inputSms":false}"""))
        // 4. POST /
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html><body>OK</body></html>"))
        // 5. GET /home 校验
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """<div class="query-user"><li class="list-group-item"><label>总可用流量：</label>20.00 GB</li></div>""",
            ),
        )
        val outcome = inetClient.submitCredentials(challenge, "202600000001", "secret", "ABCD")
        assertTrue(outcome is InetClient.InetLoginOutcome.Success)

        // 6. GET /home 业务查询
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """<div class="query-user"><li class="list-group-item"><label>总可用流量：</label>19.50 GB</li></div>""",
            ),
        )
        val home = inetClient.home()
        assertEquals("19.50 GB", home.account.availableTraffic)
    }

    @Test(expected = UpstreamException.InetAuthRequired::class)
    fun `inetClient throws InetAuthRequired when redirected to login`() = runTest {
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/login"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""<form id="login-form"></form>"""))
        inetClient.home()
    }

    @Test(expected = UpstreamException.SessionExpired::class)
    fun `inetClient throws SessionExpired when redirected to wengine-auth gateway`() = runTest {
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/wengine-auth/login"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>gateway</html>"))
        inetClient.home()
    }

    @Test
    fun `portalClient fetches columns notices and detail with separate notice login`() = runTest {
        // 1. /getLoginUser -> 401 触发 CAS 建会话
        server.enqueue(MockResponse().setResponseCode(401))
        // 2. /authserver/login?service=... -> 200
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>portal ok</html>"))
        // 3. /getLoginUser -> 200
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"errcode":"0","data":{"userAccount":"202600000001"}}"""),
        )
        // 4. getNoticeListByColumnId.do
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":"0","totalCount":1,"totalPage":1,"data":[{"GGDM":"N1","GGBT":"校园停水通知","SFYD":"0","SFZD":"1"}]}""",
            ),
        )

        val page = portalClient.notices(page = 1, pageSize = 20)
        assertEquals(1, page.total)
        assertEquals("校园停水通知", page.items[0].title)
        assertTrue(page.items[0].pinned)

        // 5. ensureNoticeLogin -> 200
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>notice app ok</html>"))
        // 6. loadNoticeDetailInfo.do
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":"0","data":{"GG_DATA":{"GGDM":"N1","GGBT":"校园停水通知","GGNR":"<p>今晚23点停水</p>","YDS":88},"FJ_LIST":[]}}""",
            ),
        )
        val detail = portalClient.noticeDetail("N1")
        assertEquals("今晚23点停水", detail.content)
        assertEquals(88, detail.readCount)
    }
}
