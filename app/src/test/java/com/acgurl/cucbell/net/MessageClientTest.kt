package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.PortalNormalizer
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * i.cuc 消息中心只读接口：会话建立、应用列表、消息列表参数与详情归一化。
 */
class MessageClientTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private lateinit var server: MockWebServer
    private lateinit var messageClient: MessageClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val cookieStore = CookieStore(MemoryPersistence())
        val readOnlyJar = object : CookieJar {
            override fun loadForRequest(url: HttpUrl): List<Cookie> = cookieStore.loadForRequest(url)
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
        }
        val origin = server.url("").toString().trimEnd('/')
        messageClient = MessageClient(
            client = UpstreamHttp.newClient(readOnlyJar, followRedirects = true),
            origin = origin,
            ssoOrigin = origin,
        )
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun dispatcher(handler: (RecordedRequest) -> MockResponse): Dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            return when {
                path.startsWith("/authserver/login") -> MockResponse()
                    .setResponseCode(200)
                    .setBody("<html>message gate ok</html>")
                path == "/message_pocket_web/getCurrentUser" -> MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"code":"0000","data":{"userName":"张三"}}""")
                else -> handler(request)
            }
        }
    }

    @Test
    fun `messages builds query params and normalizes records`() = runTest {
        var listPath: String? = null
        server.dispatcher = dispatcher { request ->
            listPath = request.path
            MockResponse().setResponseCode(200).setBody(
                """
                {"code":"0000","data":{
                  "current":1,"size":20,"total":42,"pages":3,"unreadCount":7,
                  "records":[
                    {"id":"101","msgId":"M1","appId":"12","appName":"教务处",
                     "msgTitle":"<b>期末考试</b>&nbsp;安排","msgContent":"<p>请查看附件</p>",
                     "msgSendDate":"2026-12-05 10:00","isReaded":0,"collected":1,
                     "pcUrl":"https://i.cuc.edu.cn/pc","mobileUrl":"https://i.cuc.edu.cn/m"},
                    {"id":"102","appName":"学工部","msgTitle":"","msgContent":"","isReaded":1}
                  ]
                }}
                """.trimIndent(),
            )
        }

        val page = messageClient.messages(page = 1, pageSize = 20, appId = "12", unreadOnly = true)

        assertEquals("/message_pocket_web/user/msg?current=1&size=20&sendType=-1&appId=12&unread=0", listPath)
        assertEquals(42, page.total)
        assertEquals(3, page.totalPages)
        assertEquals(7, page.unreadCount)
        assertEquals(20, page.pageSize)
        assertEquals(2, page.items.size)

        val first = page.items[0]
        assertEquals("101", first.id)
        assertEquals("M1", first.msgId)
        assertEquals("12", first.appId)
        assertEquals("期末考试 安排", first.title)
        assertEquals("请查看附件", first.content)
        assertFalse(first.read)
        assertTrue(first.collected)
        assertEquals("https://i.cuc.edu.cn/m", first.mobileUrl)

        val second = page.items[1]
        assertTrue(second.read)
        assertNull(second.title)
        assertNull(second.content)
    }

    @Test
    fun `messages omits appId for collected filter and defaults to all apps`() = runTest {
        val paths = mutableListOf<String>()
        server.dispatcher = dispatcher { request ->
            paths.add(request.path.orEmpty())
            MockResponse().setResponseCode(200).setBody(
                """{"code":"0000","data":{"current":2,"size":10,"total":0,"pages":0,"records":[]}}""",
            )
        }

        val collected = messageClient.messages(page = 2, pageSize = 10, collectedOnly = true)
        assertEquals("/message_pocket_web/user/msg?current=2&size=10&sendType=-1&collected=1", paths[0])
        assertNull(collected.appId)

        messageClient.messages(page = 1, pageSize = 10)
        assertEquals("/message_pocket_web/user/msg?current=1&size=10&sendType=-1&appId=-1", paths[1])
    }

    @Test
    fun `apps normalizes unread counts and latest content`() = runTest {
        server.dispatcher = dispatcher {
            MockResponse().setResponseCode(200).setBody(
                """
                {"code":"0000","data":[
                  {"appId":"12","appName":"教务处","total":30,"unReadMsgCount":5,
                   "unexpiredUnreadNum":2,"latestMsgSendDate":"2026-12-05 10:00",
                   "latestMsgContent":"<p>最新一条</p>"},
                  {}
                ]}
                """.trimIndent(),
            )
        }

        val apps = messageClient.apps()
        assertEquals(1, apps.size)
        assertEquals("12", apps[0].appId)
        assertEquals(30, apps[0].total)
        assertEquals(5, apps[0].unread)
        assertEquals(2, apps[0].unexpiredUnread)
        assertEquals("最新一条", apps[0].latestContent)
    }

    @Test
    fun `detail normalizes channels attachments and links`() = runTest {
        var detailPath: String? = null
        server.dispatcher = dispatcher { request ->
            detailPath = request.path
            MockResponse().setResponseCode(200).setBody(
                """
                {"code":"0000","data":{
                  "msgId":"M1","appName":"教务处","msgTitle":"考试安排",
                  "msgContent":"<p>第一段</p><p>第二段</p>","msgSendDate":"2026-12-05 10:00",
                  "sendType":[2,3,9],
                  "pcRedirectUrl":"https://i.cuc.edu.cn/pc","mobileRedirectUrl":"https://i.cuc.edu.cn/m",
                  "urlDesc":"查看详情",
                  "attachments":[
                    {"id":"a1","originalFileName":"安排.pdf","fileSize":20480,"fileType":"pdf"},
                    {}
                  ]
                }}
                """.trimIndent(),
            )
        }

        val detail = messageClient.detail(id = "101", msgId = "M1", appId = "12")

        assertEquals("/message_pocket_web/user/msg/msgDetail?id=101&msgId=M1&appId=12", detailPath)
        assertEquals("M1", detail.msgId)
        // htmlToPlainText 对 </p> 只产出一个换行，段落之间不插空行
        assertEquals("第一段\n第二段", detail.content)
        assertEquals(listOf("中传APP", "邮箱", "9"), detail.channels)
        assertEquals("https://i.cuc.edu.cn/m", detail.mobileUrl)
        assertEquals("查看详情", detail.urlDesc)
        assertEquals(1, detail.attachments.size)
        assertEquals("安排.pdf", detail.attachments[0].name)
        assertEquals(20480L, detail.attachments[0].size)
    }

    @Test
    fun `requests rebuild session once when the first call is unauthorized`() = runTest {
        val loginHits = AtomicInteger(0)
        val listHits = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/authserver/login") -> {
                        loginHits.incrementAndGet()
                        MockResponse().setResponseCode(200).setBody("<html>gate ok</html>")
                    }
                    path == "/message_pocket_web/getCurrentUser" -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"code":"0000","data":{"userName":"张三"}}""")
                    path.startsWith("/message_pocket_web/user/msg") -> {
                        if (listHits.incrementAndGet() == 1) {
                            MockResponse().setResponseCode(401)
                        } else {
                            MockResponse().setResponseCode(200).setBody(
                                """{"code":"0000","data":{"current":1,"size":20,"total":0,"pages":0,"records":[]}}""",
                            )
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val page = messageClient.messages()
        assertEquals(0, page.total)
        assertEquals(2, listHits.get())
        // 首次建会话 + 401 后强制重建一次
        assertEquals(2, loginHits.get())
    }

    @Test
    fun `non zero code throws upstream failure`() = runTest {
        server.dispatcher = dispatcher {
            MockResponse().setResponseCode(200).setBody("""{"code":"9999","msg":"消息服务异常"}""")
        }
        val err = runCatching { messageClient.messages() }.exceptionOrNull()
        assertTrue(err is UpstreamException.UpstreamFailure)
        assertEquals("消息服务异常", err?.message)
    }

    @Test(expected = UpstreamException.SessionExpired::class)
    fun `sso login page during gate throws SessionExpired`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path.orEmpty().startsWith("/authserver/login")) {
                    return MockResponse().setResponseCode(200)
                        .setBody("""<html><title>统一身份认证</title></html>""")
                }
                return MockResponse().setResponseCode(404)
            }
        }
        messageClient.messages()
    }

    @Test
    fun `normalizers derive appId from inbox url and drop empty rows`() {
        val row = json.parseToJsonElement(
            """{"id":"1","msgTitle":"标题","inboxUrl":"https://i.cuc.edu.cn/x?foo=1&appId=77#top"}""",
        ).jsonObject
        val item = PortalNormalizer.normalizeMessageItem(row)
        assertEquals("77", item?.appId)

        assertNull(PortalNormalizer.normalizeMessageItem(json.parseToJsonElement("{}").jsonObject))
        assertNull(PortalNormalizer.normalizeMessageApp(json.parseToJsonElement("{}").jsonObject))
        assertNull(PortalNormalizer.normalizeMessageDetail(json.parseToJsonElement("{}").jsonObject))
        assertEquals("标题 & <标签>", PortalNormalizer.messageTitle("标题 &amp; &lt;标签&gt;"))
        assertNull(PortalNormalizer.messageTitle("   "))
        assertEquals("微信服务号", PortalNormalizer.messageSendTypeLabel("7"))
        assertEquals("8", PortalNormalizer.messageSendTypeLabel("8"))
    }
}
