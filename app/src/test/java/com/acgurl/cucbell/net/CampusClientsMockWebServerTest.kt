package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.CardBills
import com.acgurl.cucbell.parsing.CardBillsSource
import com.acgurl.cucbell.parsing.CardTradeType
import com.acgurl.cucbell.parsing.ClassroomSlotStatus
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
import java.time.YearMonth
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
    private lateinit var classroomClient: ClassroomClient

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
        classroomClient = ClassroomClient(
            client = businessClient,
            origin = origin,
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

    private fun enqueueCardQuickBootstrap() {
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
    }

    @Test
    fun `cardClient bills falls back to paginated consumption transactions when monthly bill api returns empty`() = runTest {
        enqueueCardQuickBootstrap()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"success":true,"resultData":[]}"""),
        )

        val page1Rows = buildList {
            repeat(30) {
                add("""{"mername":"一食堂","txname":"POS消费","txamt":-100,"balance":5000,"txdate":"2026-10-12 12:00:00"}""")
            }
            repeat(20) {
                add("""{"mername":"二食堂","txname":"POS消费","txamt":-250,"balance":4500,"txdate":"2026-11-15 18:00:00"}""")
            }
        }.joinToString(",")
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"success":true,"resultData":{"total":52,"rows":[$page1Rows]}}""",
            ),
        )

        val page2Rows = listOf(
            """{"mername":"超市","txname":"POS消费","txamt":-500,"balance":4000,"txdate":"2026-11-28 09:00:00"}""",
            """{"mername":"咖啡吧","txname":"POS消费","txamt":-1234,"balance":2766,"txdate":"2026-12-03 10:30:00"}""",
        ).joinToString(",")
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"success":true,"resultData":{"total":52,"rows":[$page2Rows]}}""",
            ),
        )

        val bills = cardClient.bills(
            months = 3,
            source = CardBillsSource.AUTO,
            now = YearMonth.of(2026, 12),
        )

        assertEquals(CardBills.SOURCE_TRANSACTIONS, bills.source)
        assertEquals(3, bills.months.size)
        assertEquals("2026-10", bills.months[0].month)
        assertEquals(30.00, bills.months[0].amount, 0.001)
        assertEquals(30, bills.months[0].count)
        assertEquals("2026-11", bills.months[1].month)
        assertEquals(55.00, bills.months[1].amount, 0.001)
        assertEquals(21, bills.months[1].count)
        assertEquals("2026-12", bills.months[2].month)
        assertEquals(12.34, bills.months[2].amount, 0.001)
        assertEquals(1, bills.months[2].count)

        server.takeRequest()
        server.takeRequest()
        val billsReq = server.takeRequest()
        assertTrue(billsReq.path.orEmpty().contains("/bill/queryUserMonthlybillHalfOfYear"))

        val txReq1 = server.takeRequest()
        assertTrue(txReq1.path.orEmpty().contains("/business/thirdQuerSelfTrade"))
        val body1 = Json.parseToJsonElement(txReq1.body.readUtf8()).jsonObject
        assertEquals("2026-10-01", body1["starttime"]?.jsonPrimitive?.content)
        assertEquals("2026-12-31", body1["endtime"]?.jsonPrimitive?.content)
        assertEquals("1", body1["tradetype"]?.jsonPrimitive?.content)
        assertEquals("50", body1["pageSize"]?.jsonPrimitive?.content)
        assertEquals("0", body1["pageNumber"]?.jsonPrimitive?.content)

        val txReq2 = server.takeRequest()
        assertTrue(txReq2.path.orEmpty().contains("/business/thirdQuerSelfTrade"))
        val body2 = Json.parseToJsonElement(txReq2.body.readUtf8()).jsonObject
        assertEquals("1", body2["pageNumber"]?.jsonPrimitive?.content)
        assertEquals("50", body2["pageSize"]?.jsonPrimitive?.content)
        assertEquals("1", body2["tradetype"]?.jsonPrimitive?.content)
    }

    @Test
    fun `cardClient bills uses upstream result directly when non-zero`() = runTest {
        enqueueCardQuickBootstrap()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"success":true,"resultData":[1050,0,25000]}"""),
        )

        val bills = cardClient.bills(
            months = 3,
            source = CardBillsSource.AUTO,
            now = YearMonth.of(2026, 12),
        )

        assertEquals(CardBills.SOURCE_BILLS, bills.source)
        assertEquals(3, bills.months.size)
        assertEquals(10.50, bills.months[0].amount, 0.001)
        assertEquals(0.0, bills.months[1].amount, 0.001)
        assertEquals(250.0, bills.months[2].amount, 0.001)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `cardClient bills falls back to transactions when monthly bill api returns upstream failure in auto mode`() = runTest {
        enqueueCardQuickBootstrap()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"success":false,"message":"暂不支持"}"""),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"success":true,"resultData":{"total":1,"rows":[{"mername":"一食堂","txname":"消费","txamt":-1850,"balance":8150,"txdate":"2026-12-03 12:00:00"}]}}""",
            ),
        )

        val bills = cardClient.bills(
            months = 3,
            source = CardBillsSource.AUTO,
            now = YearMonth.of(2026, 12),
        )

        assertEquals(CardBills.SOURCE_TRANSACTIONS, bills.source)
        assertEquals(0.0, bills.months[0].amount, 0.001)
        assertEquals(0, bills.months[0].count)
        assertEquals(18.50, bills.months[2].amount, 0.001)
        assertEquals(1, bills.months[2].count)
    }

    @Test
    fun `cardClient ledger fetches all-type paginated transactions and derives monthly consumption trend`() = runTest {
        enqueueCardQuickBootstrap()

        val page1Rows = buildList {
            repeat(48) { idx ->
                val day = (idx % 28) + 1
                val dayStr = day.toString().padStart(2, '0')
                add("""{"mername":"一食堂","txname":"POS消费","txamt":-100,"balance":5000,"txdate":"2026-11-$dayStr 12:00:00"}""")
            }
            add("""{"mername":"微信","txname":"校园卡充值","txamt":10000,"balance":15000,"txdate":"2026-11-29 09:00:00"}""")
            add("""{"mername":"校资助","txname":"餐补发放","txamt":5000,"balance":20000,"txdate":"2026-10-15 08:00:00"}""")
        }.joinToString(",")
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"success":true,"resultData":{"total":52,"rows":[$page1Rows]}}""",
            ),
        )

        val page2Rows = listOf(
            """{"mername":"电费","txname":"转账支出","txamt":-2000,"balance":18000,"txdate":"2026-12-01 10:00:00"}""",
            """{"mername":"二食堂","txname":"POS消费","txamt":-1500,"balance":16500,"txdate":"2026-12-03 18:30:00"}""",
        ).joinToString(",")
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"success":true,"resultData":{"total":52,"rows":[$page2Rows]}}""",
            ),
        )

        val ledger = cardClient.ledger(
            months = 3,
            now = YearMonth.of(2026, 12),
        )

        assertEquals(52, ledger.transactions.size)
        assertEquals("2026-12-03 18:30:00", ledger.transactions.first().time)
        assertEquals("2026-10-15 08:00:00", ledger.transactions.last().time)

        assertEquals(CardBills.SOURCE_TRANSACTIONS, ledger.bills.source)
        assertEquals(3, ledger.bills.months.size)
        assertEquals(0.0, ledger.bills.months[0].amount, 0.001)
        assertEquals(0, ledger.bills.months[0].count)
        assertEquals(48.0, ledger.bills.months[1].amount, 0.001)
        assertEquals(48, ledger.bills.months[1].count)
        assertEquals(15.0, ledger.bills.months[2].amount, 0.001)
        assertEquals(1, ledger.bills.months[2].count)

        assertEquals(4, server.requestCount)
        server.takeRequest()
        server.takeRequest()
        val req1 = server.takeRequest()
        val req2 = server.takeRequest()
        assertTrue(req1.path.orEmpty().contains("/business/thirdQuerSelfTrade"))
        assertTrue(req2.path.orEmpty().contains("/business/thirdQuerSelfTrade"))
        val body1 = Json.parseToJsonElement(req1.body.readUtf8()).jsonObject
        val body2 = Json.parseToJsonElement(req2.body.readUtf8()).jsonObject
        assertEquals("2026-10-01", body1["starttime"]?.jsonPrimitive?.content)
        assertEquals("2026-12-31", body1["endtime"]?.jsonPrimitive?.content)
        assertEquals("-1", body1["tradetype"]?.jsonPrimitive?.content)
        assertEquals("50", body1["pageSize"]?.jsonPrimitive?.content)
        assertEquals("0", body1["pageNumber"]?.jsonPrimitive?.content)
        assertEquals("1", body2["pageNumber"]?.jsonPrimitive?.content)
        assertEquals("-1", body2["tradetype"]?.jsonPrimitive?.content)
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

    @Test
    fun `parseInetLoginForm detects captcha presence and reversed img attributes`() {
        val noCaptcha = InetClient.parseInetLoginForm(
            """<html><head><meta name="csrf-token" content="c1"/></head><body><input id="public" value="pk1"/><input name="LoginForm[username]"/></body></html>""",
        )
        assertEquals("c1", noCaptcha.csrfToken)
        assertEquals("pk1", noCaptcha.publicKey)
        assertEquals(false, noCaptcha.captchaRequired)
        assertEquals(null, noCaptcha.captchaUrl)

        val reversedImg = InetClient.parseInetLoginForm(
            """<html><head><meta name="csrf-token" content="c2"/></head><body><input id="public" value="pk2"/><img src="/site/captcha?v=2" id="loginform-verifycode-image"/></body></html>""",
        )
        assertEquals(true, reversedImg.captchaRequired)
        assertEquals("/site/captcha?v=2", reversedImg.captchaUrl)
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
    fun `inetClient replays validate-user once when gateway downgrades the POST to GET`() = runTest {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val pubBase64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)

        // 1. GET / + 2. GET /site/captcha
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """<html><head><meta name="csrf-token" content="csrf-abc"/></head><body><input id="public" value="$pubBase64"/><img id="loginform-verifycode-image" src="/site/captcha"/></body></html>""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("PNG_BYTES"))
        val challenge = inetClient.startLoginChallenge()

        // 3. 网关票据失效：302 → 302 → 落回 /site/validate-user（此时已被降级为 GET）
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/wengine-auth/login"))
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/site/validate-user"))
        server.enqueue(MockResponse().setResponseCode(400).setBody("Bad Request (#400): 非法请求"))
        // 4. 原样重放 POST /site/validate-user，拿到正常 JSON
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"inputSms":false}"""))
        // 5. finalizeLogin: POST / 成功后会 302 到 /home（不得重放）
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/home"))
        // 6. 跟随 302 落到 /home
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """<div class="query-user"><li class="list-group-item"><label>总可用流量：</label>20.00 GB</li></div>""",
            ),
        )
        // 7. finalizeLogin 随后再单独 GET /home 做会话校验
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>done</html>"))

        val outcome = inetClient.submitCredentials(challenge, "202600000001", "secret", "ABCD")
        assertTrue(outcome is InetClient.InetLoginOutcome.Success)

        val recorded = (0 until server.requestCount).map { server.takeRequest() }
        assertEquals(
            listOf("/site/validate-user", "/site/validate-user", "/"),
            recorded.filter { it.method == "POST" }.map { it.path },
        )
        val replay = recorded.last { it.method == "POST" && it.path == "/site/validate-user" }
        assertEquals("ABCD", replay.body.readUtf8().formField("LoginForm[verifyCode]"))
    }

    @Test
    fun `inetClient reports session rejection instead of parse error when validate-user returns 400 text`() = runTest {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val pubBase64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """<html><head><meta name="csrf-token" content="csrf-abc"/></head><body><input id="public" value="$pubBase64"/><img id="loginform-verifycode-image" src="/site/captcha"/></body></html>""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("PNG_BYTES"))
        val challenge = inetClient.startLoginChallenge()

        server.enqueue(MockResponse().setResponseCode(400).setBody("Bad Request (#400): 您提交的数据无法被验证。"))

        val err = runCatching { inetClient.submitCredentials(challenge, "202600000001", "secret", "ABCD") }
            .exceptionOrNull()
        assertTrue(err is UpstreamException.UpstreamFailure)
        assertTrue(err!!.message.orEmpty().contains("登录页会话已失效"))
        // 不重放：直接 400 的响应不是网关降级造成的
        assertEquals(3, server.requestCount)
    }

    /** 从 `application/x-www-form-urlencoded` 请求体里取某个字段值（测试内的小工具）。 */
    private fun String.formField(name: String): String? =
        split('&').map { it.split('=', limit = 2) }
            .firstOrNull { java.net.URLDecoder.decode(it[0], "UTF-8") == name }
            ?.getOrNull(1)
            ?.let { java.net.URLDecoder.decode(it, "UTF-8") }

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

    @Test
    fun `classroomClient parses nested base buildings and retries calendar on UN_AUTH`() = runTest {
        // 1. ensureLogin -> 200
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 2. /api/topic/resource-list
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"e":"OK","m":"","d":{"data":[{"base":{"id":1002,"name":"教室借用（立德楼1教1-3层）"}},{"base":{"id":1211,"name":"教室借用（博学楼48教1-5层）"}}]}}""",
            ),
        )

        val buildings = classroomClient.buildings()
        assertEquals(2, buildings.size)
        assertEquals("1002", buildings[0].id)
        assertEquals("立德楼1教1-3层", buildings[0].name)
        assertEquals("1211", buildings[1].id)
        assertEquals("博学楼48教1-5层", buildings[1].name)

        // 3. calendar -> UN_AUTH
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"e":"UN_AUTH","m":"未登录","d":null}"""))
        // 4. ensureLogin(force=true) -> 200
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>re-authed</html>"))
        // 5. calendar retry -> OK
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"e":"OK","m":"","d":{"time":[{"id":138728,"str_time":"08:00-08:50"}],"resource":[{"id":12232,"name":"一教104@座位数量65"}],"data":[{"date":"2026-12-07","resource_id":12232,"time_id":138728,"status":0}]}}""",
            ),
        )

        val cal = classroomClient.calendar("1002", "2026-12-07")
        assertEquals("1002", cal.buildingId)
        assertEquals("2026-12-07", cal.date)
        assertEquals(1, cal.rooms.size)
        assertEquals("一教104", cal.rooms[0].name)
        assertEquals(65, cal.rooms[0].seats)
        assertEquals(ClassroomSlotStatus.FREE, cal.rooms[0].statusFor("138728"))
    }
}
