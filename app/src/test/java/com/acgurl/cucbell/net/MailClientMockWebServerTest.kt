package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.MailSystemFolder
import com.acgurl.cucbell.parsing.maskMailMobile
import com.acgurl.cucbell.util.Dates
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 校内邮箱客户端协议测试（MockWebServer）：
 * 单点落地、正常/缺字段归一化、分页参数、FA_INVALID_SESSION 与 401、短信 2FA 分支。
 * 测试夹具只使用 example.test 占位地址与占位手机号，不写入任何真实邮箱或号码。
 */
class MailClientMockWebServerTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private lateinit var server: MockWebServer
    private lateinit var cookieStore: CookieStore
    private lateinit var origin: String
    private lateinit var client: MailClient

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        origin = server.url("").toString().trimEnd('/')
        cookieStore = CookieStore(MemoryPersistence())
        client = MailClient(
            client = UpstreamHttp.newClient(cookieStore, followRedirects = true),
            cookieStore = cookieStore,
            appsOrigin = origin,
            entryOrigin = origin,
            hostAllowed = { true },
        )
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun `normal folders list detail are normalized and readMessage never marks read`() = runTest {
        val sentEpoch = LocalDateTime.parse("2026-12-07T09:30:00")
            .atZone(shanghai)
            .toInstant()
            .toEpochMilli()
        enqueueLogin("SID-NORMAL")
        server.enqueue(
            rpc(
                """{"code":"S_OK","var":[
                    {"id":"1","name":"收件箱","flags":{"system":true},"stats":{"messageCount":12,"unreadMessageCount":3}},
                    {"id":"5","flags":{"system":true},"stats":{"messageCount":4,"unreadMessageCount":0}}
                ]}""",
            ),
        )
        server.enqueue(
            rpc(
                """{"code":"S_OK","total":45,"var":[
                    {"id":"m1","fid":"1","subject":"期中安排","from":{"name":"教务","address":"fixture@example.test"},
                     "sentDate":${sentEpoch / 1000},"receivedDate":${sentEpoch / 1000},
                     "flags":{"read":false,"attached":true},"priority":1,"size":2048},
                    {"id":"m2","fid":"1","subject":"讲座通知","from":"学生会","sentDate":${sentEpoch / 1000 - 60},
                     "flags":{"read":true,"attached":false},"size":512}
                ]}""",
            ),
        )
        server.enqueue(
            rpc(
                """{"code":"S_OK","var":{
                    "id":"m1","fid":"1","subject":"期中安排",
                    "from":{"name":"教务","address":"fixture@example.test"},
                    "to":[{"address":"someone@example.test"}],
                    "sentDate":${sentEpoch / 1000},
                    "text":{"content":"正文第一段\n正文第二段"},
                    "html":{"content":"<p>正文第一段</p>"},
                    "attachments":[
                        {"id":"a1","filename":"安排.pdf","contentType":"application/pdf","estimateSize":4096,"inlined":false}
                    ]
                }}""",
            ),
        )

        val folders = client.folders()
        assertEquals(2, folders.size)
        assertEquals("收件箱", folders[0].name)
        assertEquals(3, folders[0].unreadCount)
        assertEquals("垃圾邮件", folders[1].name)

        val page = client.messages(folderId = MailSystemFolder.INBOX, start = 0, limit = 30)
        assertEquals(45, page.total)
        assertEquals(2, page.items.size)
        val first = page.items[0]
        assertEquals("期中安排", first.subject)
        assertEquals("教务 <fixture@example.test>", first.from)
        assertEquals(sentEpoch, first.sentAtEpochMillis)
        assertEquals("12-07 09:30", Dates.formatLocalDateTime(first.sentAtEpochMillis!!, shanghai))
        assertFalse(first.read!!)
        assertTrue(first.hasAttachment!!)
        assertEquals(2048L, first.sizeBytes)

        val detail = client.detail("m1")
        assertEquals("期中安排", detail.subject)
        assertEquals("正文第一段\n正文第二段", detail.bodyText)
        assertEquals(1, detail.attachments.size)
        assertEquals("安排.pdf", detail.attachments[0].fileName)
        assertEquals(4096L, detail.attachments[0].sizeBytes)
        assertTrue(detail.to!!.contains("someone@example.test"))

        // 请求序列：GET 单点入口 → 落地页 → 三个 RPC
        val loginReq = server.takeRequest()
        assertEquals("GET", loginReq.method)
        assertEquals("/api/sso/go/mail/", loginReq.path)
        server.takeRequest()
        val foldersReq = server.takeRequest()
        assertEquals("POST", foldersReq.method)
        assertTrue(foldersReq.path.orEmpty().startsWith("/js6/s"))
        assertTrue(foldersReq.path.orEmpty().contains("sid=SID-NORMAL"))
        assertTrue(foldersReq.getHeader("Content-Type").orEmpty().startsWith("text/x-json"))
        assertTrue(foldersReq.getHeader("Origin").orEmpty().contains(origin))
        assertTrue(foldersReq.getHeader("Referer").orEmpty().contains("main.jsp?sid=SID-NORMAL"))
        val foldersBody = Json.parseToJsonElement(foldersReq.body.readUtf8()).jsonObject
        assertEquals("true", foldersBody["stats"]?.jsonPrimitive?.content)
        assertEquals("false", foldersBody["threads"]?.jsonPrimitive?.content)

        val listReq = server.takeRequest()
        val listBody = Json.parseToJsonElement(listReq.body.readUtf8()).jsonObject
        assertEquals("1", listBody["fid"]?.jsonPrimitive?.content)
        assertEquals("0", listBody["start"]?.jsonPrimitive?.content)
        assertEquals("30", listBody["limit"]?.jsonPrimitive?.content)
        assertEquals("date", listBody["order"]?.jsonPrimitive?.content)
        assertEquals("true", listBody["returnTotal"]?.jsonPrimitive?.content)

        val detailReq = server.takeRequest()
        val detailBody = Json.parseToJsonElement(detailReq.body.readUtf8()).jsonObject
        assertEquals("m1", detailBody["id"]?.jsonPrimitive?.content)
        assertEquals("both", detailBody["mode"]?.jsonPrimitive?.content)
        assertEquals("false", detailBody["markRead"]?.jsonPrimitive?.content)
    }

    @Test
    fun `missing fields and malformed entries are skipped without blocking the page`() = runTest {
        enqueueLogin("SID-PARTIAL")
        server.enqueue(
            rpc(
                """{"code":"S_OK","var":[
                    {"id":"1"},
                    {"id":"","name":"坏文件夹"},
                    {"name":"无 id 文件夹"},
                    {"id":"5","flags":{"system":true},"stats":{"unreadMessageCount":"7"}}
                ]}""",
            ),
        )
        server.enqueue(
            rpc(
                """{"code":"S_OK","total":4,"var":[
                    {"id":"m1"},
                    {"id":"m2","subject":123,"from":"单字符串","sentDate":"2026-12-07 09:30:00",
                     "flags":{"read":"true","attached":"0"}},
                    {"subject":"无 id 跳过"},
                    {"id":"m4","from":[{"name":"甲"},{"address":"b@example.test"}],
                     "sentDate":0,"size":"12 KB"}
                ]}""",
            ),
        )
        server.enqueue(
            rpc(
                """{"code":"S_OK","var":{
                    "id":"m1",
                    "html":{"content":"<p>Hello <b>World</b></p>"},
                    "attachments":[{"filename":"a.pdf"},{"id":""},"not-an-object"]
                }}""",
            ),
        )

        val folders = client.folders()
        assertEquals(2, folders.size)
        assertEquals("收件箱", folders.first { it.id == "1" }.name)
        assertNull(folders.first { it.id == "1" }.unreadCount)
        assertEquals(7, folders.first { it.id == "5" }.unreadCount)

        val page = client.messages()
        assertEquals(4, page.total)
        assertEquals(3, page.items.size)
        val m2 = page.items.first { it.id == "m2" }
        assertEquals("123", m2.subject)
        assertEquals("单字符串", m2.from)
        assertEquals(
            LocalDateTime.parse("2026-12-07T09:30:00").atZone(shanghai).toInstant().toEpochMilli(),
            m2.sentAtEpochMillis,
        )
        assertEquals(true, m2.read)
        assertEquals(false, m2.hasAttachment)
        assertEquals("甲, b@example.test", page.items.first { it.id == "m4" }.from)
        assertNull(page.items.first { it.id == "m4" }.sentAtEpochMillis)
        assertNull(page.items.first { it.id == "m4" }.sizeBytes)

        val detail = client.detail("m1")
        assertNull(detail.subject)
        assertEquals("Hello World", detail.bodyText)
        assertEquals(1, detail.attachments.size)
        assertEquals("a.pdf", detail.attachments[0].fileName)
        assertNull(detail.attachments[0].id)
        assertTrue(detail.attachments[0].inlined.not())
    }

    @Test
    fun `list paging sends zero based start limit and unread filter`() = runTest {
        enqueueLogin("SID-PAGE")
        server.enqueue(
            rpc("""{"code":"S_OK","total":45,"var":[{"id":"m21","subject":"第二页"}]}"""),
        )

        val page = client.messages(
            folderId = MailSystemFolder.INBOX,
            start = 20,
            limit = 20,
            unreadOnly = true,
        )
        assertEquals(45, page.total)
        assertEquals("m21", page.items.single().id)

        server.takeRequest()
        server.takeRequest()
        val listReq = server.takeRequest()
        val body = Json.parseToJsonElement(listReq.body.readUtf8()).jsonObject
        assertEquals("20", body["start"]?.jsonPrimitive?.content)
        assertEquals("20", body["limit"]?.jsonPrimitive?.content)
        val filter = body["filter"]?.jsonObject
        val flags = filter?.get("flags")?.jsonObject
        assertEquals("false", flags?.get("read")?.jsonPrimitive?.content)
    }

    @Test
    fun `HTTP 401 discards session and surfaces SessionExpired after relogin fails`() = runTest {
        enqueueLogin("SID-EXPIRED")
        server.enqueue(MockResponse().setResponseCode(401).setBody("expired"))
        enqueueCasLogin()

        val error = expectFailure<UpstreamException.SessionExpired> { client.folders() }
        assertTrue(error.message.orEmpty().contains("过期"))
    }

    @Test
    fun `FA_INVALID_SESSION body is treated as session expiry`() = runTest {
        enqueueLogin("SID-INVALID")
        server.enqueue(rpc("""{"code":"FA_INVALID_SESSION"}"""))
        enqueueCasLogin()

        expectFailure<UpstreamException.SessionExpired> { client.folders() }
    }

    @Test
    fun `sms two factor challenge can send code and complete login`() = runTest {
        val challengeUrl = server.url(
            "/static/login/sms/index.jsp?domain=example.test&account_name=fixture%40example.test&mobile=13800001234&force2fa=1&uid=fixture-user-1&webHost=mail.example.test",
        ).toString()
        server.enqueue(
            MockResponse().setResponseCode(302).addHeader("Location", challengeUrl),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>sms challenge</html>"))

        val twoFactor = expectFailure<MailTwoFactorRequired> { client.folders() }
        assertEquals("example.test", twoFactor.challenge.domain)
        assertEquals("13800001234", twoFactor.challenge.mobile)
        assertEquals("138****1234", maskMailMobile(twoFactor.challenge.mobile))
        assertTrue(twoFactor.challenge.force2fa)

        server.enqueue(MockResponse().setResponseCode(200).setBody("0"))
        assertEquals(
            MailClient.SmsCodeSendResult.SENT,
            client.sendSmsCode(twoFactor.challenge),
        )
        server.takeRequest() // GET 单点入口
        server.takeRequest() // 落地验证页
        val sendReq = server.takeRequest()
        assertEquals("GET", sendReq.method)
        assertTrue(sendReq.path.orEmpty().startsWith("/login/sms/send_code.jsp"))
        assertTrue(sendReq.path.orEmpty().contains("domain=example.test"))
        assertTrue(sendReq.path.orEmpty().contains("account_name=fixture%40example.test"))
        assertEquals(challengeUrl, sendReq.getHeader("Referer"))
        assertEquals("XMLHttpRequest", sendReq.getHeader("X-Requested-With"))

        server.enqueue(
            MockResponse().setResponseCode(302).addHeader("Location", "$origin/mailbox?sid=SID-2FA"),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>webmail</html>"))
        client.submitSmsCode(twoFactor.challenge, "123456")

        val submitReq = server.takeRequest()
        assertEquals("POST", submitReq.method)
        assertTrue(submitReq.path.orEmpty().startsWith("/login/mobileLogin?"))
        val form = submitReq.body.readUtf8()
        assertTrue(form.contains("domain=example.test"))
        assertTrue(form.contains("account_name=fixture%40example.test"))
        assertTrue(form.contains("code=123456"))
        assertTrue(form.contains("pass_2fa="))
        assertTrue(form.contains("autoEntry=true"))

        // 消耗 mobileLogin 的 302 落地请求；随后 RPC 应沿用 2FA 建立的会话，不再重新单点登录。
        server.takeRequest()
        server.enqueue(
            rpc("""{"code":"S_OK","var":[{"id":"1","name":"收件箱","stats":{"unreadMessageCount":2}}]}"""),
        )
        val folders = client.folders()
        assertEquals(2, folders.single().unreadCount)
        val rpcReq = server.takeRequest()
        assertTrue(rpcReq.path.orEmpty().contains("sid=SID-2FA"))
        assertEquals(6, server.requestCount)
    }

    private fun enqueueLogin(sid: String) {
        val landing = "$origin/mailbox?sid=$sid"
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", landing)
                .addHeader("Set-Cookie", "Coremail.sid=$sid; Path=/"),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>webmail</html>"))
    }

    private fun enqueueCasLogin() {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "$origin/authserver/login?service=fixture"),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""<html><title>统一身份认证</title><form action="/authserver/login"></form></html>"""),
        )
    }

    private fun rpc(body: String): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "text/x-json")
            .setBody(body)

    private suspend inline fun <reified T : Throwable> expectFailure(block: suspend () -> Unit): T {
        try {
            block()
        } catch (error: Throwable) {
            if (error is T) return error
            throw error
        }
        fail("期望抛出 ${T::class.java.simpleName}")
        throw IllegalStateException("unreachable")
    }
}