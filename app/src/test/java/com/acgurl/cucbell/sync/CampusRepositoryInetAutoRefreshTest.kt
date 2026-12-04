package com.acgurl.cucbell.sync

import com.acgurl.cucbell.net.CardClient
import com.acgurl.cucbell.net.ClassroomClient
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.IdentityQrCodeClient
import com.acgurl.cucbell.net.InetClient
import com.acgurl.cucbell.net.InetCredentialStore
import com.acgurl.cucbell.net.LibraryClient
import com.acgurl.cucbell.net.PortalClient
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.net.UpstreamHttp
import kotlinx.coroutines.test.runTest
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64

class CampusRepositoryInetAutoRefreshTest {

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
        override fun encrypt(plaintext: ByteArray): ByteArray =
            ByteArray(plaintext.size) { i -> (plaintext[i].toInt() xor 0x3C).toByte() }

        override fun decrypt(ciphertext: ByteArray): ByteArray =
            ByteArray(ciphertext.size) { i -> (ciphertext[i].toInt() xor 0x3C).toByte() }
    }

    private lateinit var server: MockWebServer
    private lateinit var cookieStore: CookieStore
    private lateinit var credentialStore: InetCredentialStore
    private lateinit var repo: CampusRepository
    private lateinit var pubBase64: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        pubBase64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)

        cookieStore = CookieStore(MemoryCookiePersistence())
        credentialStore = InetCredentialStore(MemoryCredentialPersistence(), TestCipher())
        val readOnlyJar = object : CookieJar {
            override fun loadForRequest(url: HttpUrl): List<Cookie> = cookieStore.loadForRequest(url)
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
        }
        val businessClient = UpstreamHttp.newClient(cookieStore, followRedirects = true)
        val noSaveClient = UpstreamHttp.newClient(readOnlyJar, followRedirects = true)
        val origin = server.url("").toString().trimEnd('/')

        val cardClient = CardClient(businessClient, noSaveClient, cookieStore, "$origin/servicehall")
        val inetClient = InetClient(businessClient, cookieStore, origin)
        val portalClient = PortalClient(businessClient, cookieStore = cookieStore, origin = origin, ssoOrigin = origin)
        val qrClient = IdentityQrCodeClient(businessClient, origin)
        val libraryClient = LibraryClient(UpstreamHttp.newClient(CookieJar.NO_COOKIES, true), origin)
        val classroomClient = ClassroomClient(businessClient, cookieStore = cookieStore, origin = origin)

        repo = CampusRepository(
            persistence = MemoryCampusPersistence(),
            cookieStore = cookieStore,
            inetCredentialStore = credentialStore,
            cardClient = cardClient,
            inetClient = inetClient,
            portalClient = portalClient,
            identityQrCodeClient = qrClient,
            libraryClient = libraryClient,
            classroomClient = classroomClient,
        )
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun loginPageWithoutCaptchaHtml(): String =
        """<html><head><meta name="csrf-token" content="csrf-no-cap"/></head><body><form id="login-form"><input id="public" value="$pubBase64"/><input name="LoginForm[username]"/><input name="LoginForm[password]"/></form></body></html>"""

    private fun loginPageWithCaptchaHtml(): String =
        """<html><head><meta name="csrf-token" content="csrf-with-cap"/></head><body><form id="login-form"><input id="public" value="$pubBase64"/><input name="LoginForm[username]"/><input name="LoginForm[password]"/><input name="LoginForm[verifyCode]"/><img id="loginform-verifycode-image" src="/site/captcha"/></form></body></html>"""

    private fun homeHtml(traffic: String = "42.00 GB"): String =
        """<div class="query-user"><li class="list-group-item"><label>总可用流量：</label>$traffic</li></div>"""

    private fun enqueueAutoLoginSuccess(homeTraffic: String = "42.00 GB") {
        // 1. startLoginChallenge: GET /
        server.enqueue(MockResponse().setResponseCode(200).setBody(loginPageWithoutCaptchaHtml()))
        // 2. submitCredentials: POST /site/validate-user
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"inputSms":false}"""))
        // 3. finalizeLogin: POST /
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 4. finalizeLogin: GET /home
        server.enqueue(MockResponse().setResponseCode(200).setBody(homeHtml(homeTraffic)))
    }

    @Test
    fun `refreshInet silently re-logins and retries when cookie expired and no captcha required`() = runTest {
        credentialStore.save("202600000001", "secret123")

        // Initial GET /home -> redirected to /login
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/login"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(loginPageWithoutCaptchaHtml()))
        // Auto login without captcha
        enqueueAutoLoginSuccess("88.88 GB")
        // Retry refreshInetInternal: GET /home, GET /user/center, GET /user/package
        server.enqueue(MockResponse().setResponseCode(200).setBody(homeHtml("88.88 GB")))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>center</html>"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>package</html>"))

        val home = repo.refreshInet()
        assertEquals("88.88 GB", home.account.availableTraffic)
        assertTrue(repo.snapshot.value.inetLoggedIn)
    }

    @Test
    fun `loadInetDetailLogs silently re-logins and retries when cookie expired`() = runTest {
        credentialStore.save("202600000001", "secret123")

        // 1. GET /log/detail -> 302 /login
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/login"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(loginPageWithoutCaptchaHtml()))
        // 2. Auto login
        enqueueAutoLoginSuccess()
        // 3. Retry GET /log/detail
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                <table class="records-table">
                  <tbody>
                    <tr>
                      <td>202600000001</td><td>2026-12-04 08:00</td><td>2026-12-04 09:00</td>
                      <td>aa:bb:cc:dd:ee:ff</td><td>Android</td><td>10.0.0.1</td><td></td>
                      <td>默认套餐</td><td>1.20 GB</td><td>01:00:00</td>
                    </tr>
                  </tbody>
                </table>
                """.trimIndent(),
            ),
        )

        val page = repo.loadInetDetailLogs(page = 1, pageSize = 15)
        assertEquals(1, page.items.size)
        assertEquals("1.20 GB", page.items[0].usedTraffic)
    }

    @Test
    fun `refreshInet throws InetReauthRequired when captcha is required and quick reauth resumes`() = runTest {
        credentialStore.save("202600000001", "secret123")

        // 1. Initial GET /home -> 302 /login
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/login"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(loginPageWithCaptchaHtml()))
        // 2. tryAutoLogin -> GET / and GET /site/captcha (must NOT submit validate-user without captcha)
        server.enqueue(MockResponse().setResponseCode(200).setBody(loginPageWithCaptchaHtml()))
        server.enqueue(MockResponse().setResponseCode(200).setBody("CAPTCHA_IMG"))

        var caught: UpstreamException.InetReauthRequired? = null
        try {
            repo.refreshInet()
            fail("Expected InetReauthRequired")
        } catch (err: UpstreamException.InetReauthRequired) {
            caught = err
        }
        assertNotNull(caught)
        assertEquals("202600000001", caught!!.savedUsername)
        assertTrue(caught.challenge.captchaRequired)
        assertNull(caught.smsPending)
        assertFalse(repo.snapshot.value.inetLoggedIn)
        // Only 4 requests: /home, /login, / (challenge), /site/captcha — no validate-user bypass attempt
        assertEquals(4, server.requestCount)

        // 3. User enters captcha -> submitInetQuickReauth
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"inputSms":false}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(homeHtml("66.66 GB")))

        val outcome = repo.submitInetQuickReauth(caught.challenge, "XY12")
        assertTrue(outcome is InetClient.InetLoginOutcome.Success)
        assertTrue(repo.snapshot.value.inetLoggedIn)
    }

    @Test
    fun `auto login failure throws InetAutoLoginFailed without infinite retry`() = runTest {
        credentialStore.save("202600000001", "wrong-pass")

        // GET /home -> /login
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/login"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(loginPageWithoutCaptchaHtml()))
        // tryAutoLogin -> GET / + validate-user fails
        server.enqueue(MockResponse().setResponseCode(200).setBody(loginPageWithoutCaptchaHtml()))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":false,"message":"用户名或密码错误"}"""))

        try {
            repo.refreshInet()
            fail("Expected InetAutoLoginFailed")
        } catch (err: UpstreamException.InetAutoLoginFailed) {
            assertTrue(err.message.orEmpty().contains("用户名或密码错误"))
        }
        assertEquals(4, server.requestCount)
        assertFalse(repo.snapshot.value.inetLoggedIn)
    }

    @Test
    fun `retry after successful auto login stops after single retry if still unauthenticated`() = runTest {
        credentialStore.save("202600000001", "secret123")

        // First /home -> /login
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/login"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(loginPageWithoutCaptchaHtml()))
        // Auto login succeeds
        enqueueAutoLoginSuccess()
        // Retry /home still redirects to /login
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/login"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(loginPageWithoutCaptchaHtml()))

        try {
            repo.refreshInet()
            fail("Expected InetAuthRequired after single retry")
        } catch (err: UpstreamException.InetAuthRequired) {
            assertFalse(err is UpstreamException.InetReauthRequired)
        }
        assertEquals(8, server.requestCount)
        assertFalse(repo.snapshot.value.inetLoggedIn)
    }

    @Test
    fun `credential save policy and logout clear credentials`() = runTest {
        // 1. Login with rememberPassword = true
        server.enqueue(MockResponse().setResponseCode(200).setBody(loginPageWithoutCaptchaHtml()))
        val challenge1 = repo.startInetLoginChallenge()
        assertFalse(challenge1.captchaRequired)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"inputSms":false}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(homeHtml("10.00 GB")))
        server.enqueue(MockResponse().setResponseCode(200).setBody(homeHtml("10.00 GB")))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>center</html>"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>pkg</html>"))

        repo.submitInetCredentials(
            challenge = challenge1,
            username = "202600000001",
            password = "saved-password",
            verifyCode = "",
            rememberPassword = true,
        )
        assertTrue(repo.hasSavedInetCredentials())
        assertTrue(repo.inetCredentialState.value.hasCredentials)

        // 2. logoutInet clears credentials
        repo.logoutInet()
        assertFalse(repo.hasSavedInetCredentials())
        assertFalse(repo.inetCredentialState.value.hasCredentials)

        // 3. Login with rememberPassword = false clears any previous credentials
        credentialStore.save("202600000001", "old-password")
        server.enqueue(MockResponse().setResponseCode(200).setBody(loginPageWithoutCaptchaHtml()))
        val challenge2 = repo.startInetLoginChallenge()

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":true,"inputSms":false}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(homeHtml("11.00 GB")))
        server.enqueue(MockResponse().setResponseCode(200).setBody(homeHtml("11.00 GB")))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>center</html>"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>pkg</html>"))

        repo.submitInetCredentials(
            challenge = challenge2,
            username = "202600000001",
            password = "new-password",
            verifyCode = "",
            rememberPassword = false,
        )
        assertFalse(repo.hasSavedInetCredentials())

        // 4. clearAll clears credentials
        credentialStore.save("202600000001", "temp")
        assertTrue(repo.hasSavedInetCredentials())
        repo.clearAll()
        assertFalse(repo.hasSavedInetCredentials())
    }
}
