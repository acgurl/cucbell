package com.acgurl.cucbell.net

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CookieStore 行为测试（v2.0 §4.2）：
 * WebView 头导入 / 点名查找 / OkHttp 回放（域匹配 + 过期）。
 */
class CookieStoreTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private class XorCipher : CookieStore.CipherProvider {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        override fun decrypt(ciphertext: ByteArray): ByteArray = encrypt(ciphertext)
    }

    private fun store(): CookieStore = CookieStore(MemoryPersistence())

    private fun urlOf(url: String): HttpUrl = url.toHttpUrl()

    // ---------- 导入与点名查找 ----------

    @Test
    fun `import webview header stores and finds named cookie`() {
        val store = store()
        store.importFromWebViewHeader("CASTGC=ST-abc; happyVoyage=x", "sso.cuc.edu.cn")
        assertTrue(store.hasCookie("sso.cuc.edu.cn", "CASTGC"))
        assertFalse(store.hasCookie("sso.cuc.edu.cn", "not_exist"))
    }

    @Test
    fun `import with domain dot prefix still matches`() {
        val store = store()
        store.importFromWebViewHeader("CASTGC=ST-abc", ".sso.cuc.edu.cn")
        assertTrue(store.hasCookie("sso.cuc.edu.cn", "CASTGC"))
    }

    @Test
    fun `named cookie lookup is domain scoped`() {
        val store = store()
        store.importFromWebViewHeader("session=1", "courses.cuc.edu.cn")
        assertFalse(store.hasCookie("sso.cuc.edu.cn", "session"))
        assertFalse(store.hasCookie("bkjw.cuc.edu.cn", "session"))
    }

    @Test
    fun `re-import same name replaces value`() {
        val store = store()
        store.importFromWebViewHeader("CASTGC=old", "sso.cuc.edu.cn")
        store.importFromWebViewHeader("CASTGC=new", "sso.cuc.edu.cn")
        assertEquals(1, store.cookiesForDomain("sso.cuc.edu.cn").size)
        val sent = store.loadForRequest(urlOf("https://sso.cuc.edu.cn/authserver/login"))
        assertEquals("new", sent.first { it.name == "CASTGC" }.value)
    }

    @Test
    fun `blank header imports nothing`() {
        val store = store()
        store.importFromWebViewHeader(null, "sso.cuc.edu.cn")
        store.importFromWebViewHeader("", "sso.cuc.edu.cn")
        assertEquals(0, store.cookieCount())
    }

    @Test
    fun `encrypted store round trips without plaintext on disk`() = runTest {
        val persistence = MemoryPersistence()
        val store = CookieStore(persistence, XorCipher())
        store.importFromWebViewHeader("CASTGC=ST-abc", "sso.cuc.edu.cn")
        store.flush()

        assertFalse(persistence.saved.orEmpty().contains("CASTGC"))
        assertFalse(persistence.saved.orEmpty().contains("ST-abc"))

        val restored = CookieStore(persistence, XorCipher())
        restored.ensureLoaded()
        assertTrue(restored.hasCookie("sso.cuc.edu.cn", "CASTGC"))
    }

    @Test
    fun `legacy plaintext cookie store migrates to encrypted format`() = runTest {
        val persistence = MemoryPersistence()
        CookieStore(persistence).apply {
            importFromWebViewHeader("CASTGC=ST-abc", "sso.cuc.edu.cn")
            flush()
        }
        assertTrue(persistence.saved.orEmpty().contains("CASTGC"))

        val encrypted = CookieStore(persistence, XorCipher())
        encrypted.ensureLoaded()
        assertFalse(persistence.saved.orEmpty().contains("CASTGC"))
        assertTrue(encrypted.hasCookie("sso.cuc.edu.cn", "CASTGC"))

        val restored = CookieStore(persistence, XorCipher())
        restored.ensureLoaded()
        assertTrue(restored.hasCookie("sso.cuc.edu.cn", "CASTGC"))
    }

    @Test
    fun `flushSafely finishes persistence even when caller is cancelled`() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val persistence = object : CookieStore.Persistence {
            var saved: String? = null
            override suspend fun load(): String? = saved
            override suspend fun save(json: String) {
                started.complete(Unit)
                release.await()
                saved = json
            }
        }
        val store = CookieStore(persistence)
        store.importFromWebViewHeader("CASTGC=ST-abc", "sso.cuc.edu.cn")

        val job = launch { store.flushSafely() }
        started.await()
        job.cancel()
        release.complete(Unit)
        job.join()

        assertTrue(persistence.saved.orEmpty().contains("CASTGC"))
        assertTrue(persistence.saved.orEmpty().contains("ST-abc"))
    }

    // ---------- hasDomainCookies ----------

    @Test
    fun `domain cookie presence by suffix`() {
        val store = store()
        store.importFromWebViewHeader("JSESSIONID=1", "bkjw.cuc.edu.cn")
        assertTrue(store.hasDomainCookies("bkjw.cuc.edu.cn"))
        assertFalse(store.hasDomainCookies("courses.cuc.edu.cn"))
    }

    // ---------- OkHttp 回放语义 ----------

    @Test
    fun `loadForRequest sends host-only cookie to host`() {
        val store = store()
        store.importFromWebViewHeader("GS_SESSIONID=1; _WEU=2", "bkjw.cuc.edu.cn")
        val names = store.loadForRequest(urlOf("https://bkjw.cuc.edu.cn/dtjwapp/sys/wdkb/index.do"))
            .map { it.name }.toSet()
        assertTrue(names.containsAll(setOf("GS_SESSIONID", "_WEU")))
        assertTrue(store.loadForRequest(urlOf("https://courses.cuc.edu.cn/user/index")).isEmpty())
    }

    @Test
    fun `dot domain cookie serves subdomain hosts`() {
        val store = store()
        // 代理平台域 Cookie（如 platformMultilingual 设在 .cuc.edu.cn）应服务所有子域主机
        store.importFromWebViewHeader("platformMultilingual=1", ".cuc.edu.cn")
        assertTrue(store.loadForRequest(urlOf("https://bkjw.cuc.edu.cn/dtjwapp/x.do")).isNotEmpty())
        assertTrue(store.hasDomainCookies("cuc.edu.cn"))
        assertTrue(store.hasCookie("cuc.edu.cn", "platformMultilingual"))
        assertTrue(store.loadForRequest(urlOf("https://example.com/")).isEmpty())
    }

    @Test
    fun `expired stored cookie is not sent`() {
        val store = store()
        val responseUrl = urlOf("https://bkjw.cuc.edu.cn/")
        val expired = okhttp3.Cookie.Builder()
            .name("JSESSIONID").value("v1")
            .domain("bkjw.cuc.edu.cn").path("/")
            .expiresAt(System.currentTimeMillis() - 1000)
            .build()
        store.saveFromResponse(responseUrl, listOf(expired))
        assertTrue(store.loadForRequest(responseUrl).isEmpty())
    }

    @Test
    fun `session cookie without expiry is sent`() {
        val store = store()
        val responseUrl = urlOf("https://courses.cuc.edu.cn/")
        val sessionCookie = okhttp3.Cookie.Builder()
            .name("session").value("v1")
            .domain("courses.cuc.edu.cn").path("/")
            .build()
        store.saveFromResponse(responseUrl, listOf(sessionCookie))
        assertTrue(store.loadForRequest(urlOf("https://courses.cuc.edu.cn/api/todos")).isNotEmpty())
    }

    @Test
    fun `saveFromResponse replaces flat webview cookie with path-scoped cookie`() {
        val store = store()
        // WebView 导入时扁平存成 path="/"
        store.importFromWebViewHeader("_WEU=old_weu; GS_SESSIONID=gs1", "bkjw.cuc.edu.cn")
        // 403 角色切换后服务端 Set-Cookie 下发带 Path=/dtjwapp/ 的新 _WEU
        val responseUrl = urlOf("https://bkjw.cuc.edu.cn/dtjwapp/sys/funauthapp/api/changeAppRole/wdkb/1.do")
        val updatedWeu = okhttp3.Cookie.Builder()
            .name("_WEU").value("new_weu")
            .domain("bkjw.cuc.edu.cn").path("/dtjwapp/")
            .build()
        store.saveFromResponse(responseUrl, listOf(updatedWeu))

        val sent = store.loadForRequest(urlOf("https://bkjw.cuc.edu.cn/dtjwapp/sys/wdkb/modules/jshkcb/dqxnxq.do"))
        val weuCookies = sent.filter { it.name == "_WEU" }
        assertEquals(1, weuCookies.size)
        assertEquals("new_weu", weuCookies.first().value)
    }

    @Test
    fun `loadForRequest obeys RFC6265 path matching`() {
        val store = store()
        val authCookie = okhttp3.Cookie.Builder()
            .name("CASTGC").value("TGT-1")
            .domain("sso.cuc.edu.cn").path("/authserver")
            .build()
        store.saveFromResponse(urlOf("https://sso.cuc.edu.cn/authserver/login"), listOf(authCookie))

        assertEquals(1, store.loadForRequest(urlOf("https://sso.cuc.edu.cn/authserver/login")).size)
        assertEquals(0, store.loadForRequest(urlOf("https://sso.cuc.edu.cn/other")).size)
        assertTrue(store.hasSsoToken())
    }
}
