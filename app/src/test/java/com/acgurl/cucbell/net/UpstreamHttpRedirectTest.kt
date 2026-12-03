package com.acgurl.cucbell.net

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpstreamHttpRedirectTest {

    @Test
    fun `upgradeCleartextRedirectUrl upgrades same-host and cuc domain http redirects from https`() {
        val inetRoot = "https://inet.cuc.edu.cn/".toHttpUrl()
        assertEquals(
            "https://inet.cuc.edu.cn/home",
            UpstreamHttp.upgradeCleartextRedirectUrl(inetRoot, "http://inet.cuc.edu.cn/home"),
        )
        assertEquals(
            "https://inet.cuc.edu.cn/home?tab=1#top",
            UpstreamHttp.upgradeCleartextRedirectUrl(
                inetRoot,
                "http://inet.cuc.edu.cn:80/home?tab=1#top",
            ),
        )

        val gatewayUrl = "https://ng1.cuc.edu.cn/wengine-auth/login".toHttpUrl()
        assertEquals(
            "https://inet.cuc.edu.cn/home",
            UpstreamHttp.upgradeCleartextRedirectUrl(gatewayUrl, "http://inet.cuc.edu.cn/home"),
        )
    }

    @Test
    fun `upgradeCleartextRedirectUrl leaves relative, https, non-80 port, external, and http-origin untouched`() {
        val inetRoot = "https://inet.cuc.edu.cn/".toHttpUrl()
        assertNull(UpstreamHttp.upgradeCleartextRedirectUrl(inetRoot, "/home"))
        assertNull(UpstreamHttp.upgradeCleartextRedirectUrl(inetRoot, "https://inet.cuc.edu.cn/home"))
        assertNull(UpstreamHttp.upgradeCleartextRedirectUrl(inetRoot, "http://inet.cuc.edu.cn:8080/home"))
        assertNull(UpstreamHttp.upgradeCleartextRedirectUrl(inetRoot, "http://example.com/a"))

        val localHttp = "http://localhost:12345/".toHttpUrl()
        assertNull(UpstreamHttp.upgradeCleartextRedirectUrl(localHttp, "http://localhost:12345/home"))
    }

    @Test
    fun `upgradeCleartextRedirectResponse rewrites Location while preserving Set-Cookie and ignores 200`() {
        val request = Request.Builder().url("https://inet.cuc.edu.cn/").build()
        val redirectResponse = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(302)
            .message("Found")
            .header("Location", "http://inet.cuc.edu.cn/home")
            .addHeader("Set-Cookie", "PHPSESSID=xyz; Path=/")
            .body("".toResponseBody("text/html".toMediaType()))
            .build()

        val upgraded = UpstreamHttp.upgradeCleartextRedirectResponse(request, redirectResponse)
        assertEquals(302, upgraded.code)
        assertEquals("https://inet.cuc.edu.cn/home", upgraded.header("Location"))
        assertEquals(listOf("PHPSESSID=xyz; Path=/"), upgraded.headers("Set-Cookie"))

        val okResponse = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Location", "http://inet.cuc.edu.cn/home")
            .body("ok".toResponseBody("text/html".toMediaType()))
            .build()

        val untouched = UpstreamHttp.upgradeCleartextRedirectResponse(request, okResponse)
        assertEquals(200, untouched.code)
        assertEquals("http://inet.cuc.edu.cn/home", untouched.header("Location"))
    }

    @Test
    fun `upgradeCucCleartextUrl only upgrades default-port http on cuc domain`() {
        assertEquals(
            "https://inet.cuc.edu.cn/home",
            UpstreamHttp.upgradeCucCleartextUrl("http://inet.cuc.edu.cn/home"),
        )
        assertEquals(
            "https://inet.cuc.edu.cn/home?a=1",
            UpstreamHttp.upgradeCucCleartextUrl("http://inet.cuc.edu.cn:80/home?a=1"),
        )
        assertNull(UpstreamHttp.upgradeCucCleartextUrl("https://inet.cuc.edu.cn/home"))
        assertNull(UpstreamHttp.upgradeCucCleartextUrl("http://example.com/home"))
    }

    @Test
    fun `inetClient resolveUrl upgrades downgraded http captcha url`() {
        assertEquals(
            "https://inet.cuc.edu.cn/site/captcha?v=1",
            InetClient.resolveUrl("https://inet.cuc.edu.cn", "http://inet.cuc.edu.cn/site/captcha?v=1"),
        )
    }
}
