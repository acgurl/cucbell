package com.acgurl.cucbell.net

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 壳页提取测试（引擎 bkjw.js extractStudentId/extractAppId 同构验证）：
 * 输入为 2026-12-03 真实壳页 HTML 夹具。
 */
class BkjwExtractionTest {

    private val shellHtml: String =
        javaClass.classLoader.getResourceAsStream("fixtures/raw/bkjw-shell.html")!!
            .bufferedReader().readText()

    @Test
    fun `extracts student id from real shell page`() {
        val client = BkjwClient(OkHttpClient())
        assertEquals("202600000001", client.extractStudentId(shellHtml))
    }

    @Test
    fun `extracts app id from real shell page`() {
        val client = BkjwClient(OkHttpClient())
        assertEquals("4770397878132218", client.extractAppId(shellHtml))
    }

    @Test
    fun `splitTerm parses year and semester`() {
        assertEquals("2026-2027" to "1", BkjwClient.splitTerm("2026-2027-1"))
    }

    @Test(expected = UpstreamException.UpstreamFailure::class)
    fun `splitTerm rejects malformed code`() {
        BkjwClient.splitTerm("2026-1")
    }

    @Test
    fun `login html detection matches engine patterns`() {
        assertTrue(
            LoginDetection.isLoginHtml("""<form action="/authserver/login" method="post"></form>"""),
        )
        assertTrue(
            LoginDetection.isLoginHtml("""<input id="pwdEncryptSalt" value="x"/>"""),
        )
        assertTrue(
            LoginDetection.isLoginHtml("<title>统一身份认证</title>"),
        )
        assertEquals(false, LoginDetection.isLoginHtml("<html><body>课表</body></html>"))
    }
}
