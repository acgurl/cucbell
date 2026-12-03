package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.IdentityQrNormalizerTest
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

class IdentityQrCodeClientTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private lateinit var server: MockWebServer
    private lateinit var origin: String
    private lateinit var qrClient: IdentityQrCodeClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        origin = server.url("").toString().trimEnd('/')
        val cookieStore = CookieStore(MemoryPersistence())
        val http = UpstreamHttp.newClient(cookieStore, followRedirects = true)
        qrClient = IdentityQrCodeClient(client = http, ssoOrigin = origin)
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun `loadQrCode fetches page and photo once then uses 1-RTT cached fast path`() = runTest {
        val b64First = Base64.getEncoder().encodeToString("fake-png-1".toByteArray())
        val b64Second = Base64.getEncoder().encodeToString("fake-png-2".toByteArray())

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(IdentityQrNormalizerTest.SAMPLE_HTML),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"errcode":"0","validTime":15,"qrCodeImageBase64":"data:image/png;base64,$b64First"}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"errcode":"0","validTime":15,"qrCodeImageBase64":"data:image/png;base64,$b64Second"}""",
            ),
        )

        val now1 = 1_700_000_000_000L
        val first = qrClient.loadQrCode(nowMillis = now1)
        assertEquals("1167033975810387968", first.scene.id)
        assertEquals(15, first.photo.validTimeSec)
        assertEquals(b64First, first.photo.base64)
        assertEquals(now1 + 15_000L, first.expiresAtMillis)

        // 第二次调用应走缓存 1-RTT 快速路径，仅发 1 次 POST
        val second = qrClient.loadQrCode(nowMillis = now1 + 14_000L)
        assertEquals(b64Second, second.photo.base64)
        assertEquals(3, server.requestCount)

        val pageReq = server.takeRequest()
        assertEquals("GET", pageReq.method)
        assertEquals("/authserver/identityQrCode/getExIdentityQrCode.do", pageReq.path)

        val postReq1 = server.takeRequest()
        assertEquals("POST", postReq1.method)
        assertEquals("/authserver/identityQrCode/getExIdentityQrCodePhoto.htl", postReq1.path)
        assertEquals("sceneWid=1167033975810387968", postReq1.body.readUtf8())
        assertEquals("$origin/authserver/identityQrCode/getExIdentityQrCode.do", postReq1.getHeader("Referer"))
        assertEquals(origin, postReq1.getHeader("Origin"))
        assertEquals("XMLHttpRequest", postReq1.getHeader("X-Requested-With"))
        assertTrue(postReq1.getHeader("Content-Type").orEmpty().contains("application/x-www-form-urlencoded"))

        val postReq2 = server.takeRequest()
        assertEquals("POST", postReq2.method)
        assertEquals("/authserver/identityQrCode/getExIdentityQrCodePhoto.htl", postReq2.path)
    }

    @Test
    fun `loadQrCode recovers when cached photo call returns errcode 999`() = runTest {
        val b64Initial = Base64.getEncoder().encodeToString("png-init".toByteArray())
        val b64Recovered = Base64.getEncoder().encodeToString("png-recovered".toByteArray())

        // 1. 初始加载
        server.enqueue(MockResponse().setResponseCode(200).setBody(IdentityQrNormalizerTest.SAMPLE_HTML))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"errcode":"0","validTime":15,"qrCodeImageBase64":"data:image/png;base64,$b64Initial"}""",
            ),
        )
        qrClient.loadQrCode()

        // 2. 缓存路径 POST 返回 errcode=999 -> 自动重新拉页 + POST 成功
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"errcode":"999"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(IdentityQrNormalizerTest.SAMPLE_HTML))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"errcode":"0","validTime":15,"qrCodeImageBase64":"data:image/png;base64,$b64Recovered"}""",
            ),
        )

        val recovered = qrClient.loadQrCode()
        assertEquals(b64Recovered, recovered.photo.base64)
        assertEquals(5, server.requestCount)
    }

    @Test
    fun `fetchPage throws SessionExpired on CAS login redirect or login HTML`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(302)
                .addHeader("Location", "$origin/authserver/login?service=https%3A%2F%2Fsso.cuc.edu.cn%2Fauthserver%2FidentityQrCode%2FgetExIdentityQrCode.do"),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html><title>统一身份认证</title></html>"))

        val redirectErr = runCatching { qrClient.fetchPage() }.exceptionOrNull()
        assertTrue(redirectErr is UpstreamException.SessionExpired)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """<html><form action="/authserver/login"><input id="pwdEncryptSalt" value="salt"/></form></html>""",
            ),
        )
        val htmlErr = runCatching { qrClient.fetchPage() }.exceptionOrNull()
        assertTrue(htmlErr is UpstreamException.SessionExpired)
    }

    @Test
    fun `loadQrCode throws UpstreamFailure on disabled page or errcode 666`() = runTest {
        val disabledHtml = IdentityQrNormalizerTest.SAMPLE_HTML.replace("""enable: "1"""", """enable: "0"""")
        server.enqueue(MockResponse().setResponseCode(200).setBody(disabledHtml))

        val disabledErr = runCatching { qrClient.loadQrCode() }.exceptionOrNull()
        assertTrue(disabledErr is UpstreamException.UpstreamFailure)
        assertTrue(disabledErr?.message.orEmpty().contains("未启用"))

        server.enqueue(MockResponse().setResponseCode(200).setBody(IdentityQrNormalizerTest.SAMPLE_HTML))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"errcode":"666","validTime":15,"qrCodeImageBase64":"data:image/png;base64,null"}""",
            ),
        )
        val err666 = runCatching { qrClient.loadQrCode() }.exceptionOrNull()
        assertTrue(err666 is UpstreamException.UpstreamFailure)
        assertTrue(err666?.message.orEmpty().contains("场景无效"))
    }
}
