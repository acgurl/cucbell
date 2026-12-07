package com.acgurl.cucbell.net

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * CookieStore（v2.0 §4.2 核心组件）：WebView 三域 Cookie 的全量继承者与唯一 CookieJar。
 *
 * 修复要点：
 * 1. RFC6265 path-match 与最长路径优先排序 + 按 name 去重；
 * 2. WebView 导入标记 [StoredCookie.fromWebView]，当服务端下发 Set-Cookie（如 403 角色切换下发
 *    `Path=/dtjwapp/` 的 `_WEU`）时覆盖同域同名的 WebView 扁平项，彻底根除重复 Cookie 403 死循环；
 * 3. `saveFromResponse` 正确使用 `cookie.persistent` 判断持久化并处理 `expiresAt <= now` 删除语义；
 * 4. `ensureLoaded()` 使用 [Mutex] 并发保护。
 */
class CookieStore(
    private val persistence: Persistence,
    private val cipher: CipherProvider? = null,
) : CookieJar {

    /** 持久化抽象：App 用 DataStore，单测可换内存实现。 */
    interface Persistence {
        suspend fun load(): String?
        suspend fun save(json: String)
    }

    /** 落盘加密抽象；为 null 时保持明文（单测/旧数据兼容路径）。 */
    interface CipherProvider {
        fun encrypt(plaintext: ByteArray): ByteArray
        fun decrypt(ciphertext: ByteArray): ByteArray
    }

    /** 持久化 Cookie 项（域 + 路径 + 有效期，对齐引擎 cookies.js 的存储语义）。 */
    @Serializable
    data class StoredCookie(
        val name: String,
        val value: String,
        val domain: String,
        val path: String,
        val secure: Boolean = false,
        val expiresAtMillis: Long? = null,
        val hostOnly: Boolean = false,
        val fromWebView: Boolean = false,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val cookies = mutableListOf<StoredCookie>()
    private val loadMutex = Mutex()
    @Volatile private var loaded = false

    /**
     * WebView CookieManager 导出的 "name=value; name2=value2" 头 → 合并入库（设计 §4.2）。
     * WebView `CookieManager.getCookie()` 不暴露精确 Path，导入时先清理同 `(name, cleanDomain)` 旧记录，
     * 并记录其探测路径与 `fromWebView = true`，确保后续 `Set-Cookie` 可无缝替换。
     */
    fun importFromWebViewHeader(header: String?, domain: String, path: String = "/") {
        if (header.isNullOrBlank()) return
        val rawDomain = domain.trim().lowercase()
        val hasLeadingDot = rawDomain.startsWith(".")
        val cleanDomain = rawDomain.removePrefix(".")
        val normalizedPath = normalizePath(path)
        synchronized(cookies) {
            for (part in header.split(';')) {
                val index = part.indexOf('=')
                if (index <= 0) continue
                val name = part.substring(0, index).trim()
                val value = part.substring(index + 1).trim()
                if (name.isEmpty()) continue
                // 移除同域同名旧项（保留从同一站点不同更深路径导入的情况由最短/最新替换）
                cookies.removeAll { it.name == name && it.domain == cleanDomain }
                cookies.add(
                    StoredCookie(
                        name = name,
                        value = value,
                        domain = cleanDomain,
                        path = normalizedPath,
                        hostOnly = !hasLeadingDot,
                        fromWebView = true,
                    ),
                )
            }
        }
    }

    fun hasDomainCookies(domainSuffix: String): Boolean {
        val suffix = domainSuffix.lowercase().removePrefix(".")
        val now = System.currentTimeMillis()
        return synchronized(cookies) {
            cookies.any { !isExpired(it, now) && domainMatches(it.domain, suffix, hostOnly = false) }
        }
    }

    /** 指定域内是否有指定名字的 Cookie（如 sso 域的 CASTGC 点名校验）。 */
    fun hasCookie(domainSuffix: String, name: String): Boolean {
        val suffix = domainSuffix.lowercase().removePrefix(".")
        val now = System.currentTimeMillis()
        return synchronized(cookies) {
            cookies.any {
                !isExpired(it, now) &&
                    it.name == name &&
                    domainMatches(it.domain, suffix, hostOnly = false)
            }
        }
    }

    /** 统一认证有效凭证校验（兼容 CASTGC / TGC）。 */
    fun hasSsoToken(): Boolean =
        hasCookie(SSO_HOST, "CASTGC") || hasCookie(SSO_HOST, "TGC")

    /** 指定域的全部未过期 Cookie（续期模式：反向注入 WebView，设计 §4.3）。 */
    fun cookiesForDomain(domainSuffix: String): List<StoredCookie> {
        val suffix = domainSuffix.lowercase().removePrefix(".")
        val now = System.currentTimeMillis()
        return synchronized(cookies) {
            cookies.filter { !isExpired(it, now) && domainMatches(it.domain, suffix, hostOnly = false) }
        }
    }

    fun cookieCount(): Int {
        val now = System.currentTimeMillis()
        return synchronized(cookies) { cookies.count { !isExpired(it, now) } }
    }

    /** 清理指定域的 Cookie（例如单站失效重建，不影响 CASTGC）。 */
    fun clearDomain(domainSuffix: String) {
        val suffix = domainSuffix.lowercase().removePrefix(".")
        synchronized(cookies) {
            cookies.removeAll { domainMatches(it.domain, suffix, hostOnly = false) }
        }
    }

    /** 登出/换号：全清（内存 + 持久化）。 */
    suspend fun clear() {
        loadMutex.withLock {
            synchronized(cookies) { cookies.clear() }
            persistence.save(encodeStored("[]"))
            loaded = true
        }
    }

    /** 首次使用前加载持久化 Cookie（并发安全、幂等）。 */
    suspend fun ensureLoaded() {
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return@withLock
            val raw = persistence.load()
            if (!raw.isNullOrBlank()) {
                // 旧版本以明文 JSON 落盘；解密失败时回退明文解析并在成功后自动迁移为加密格式。
                val legacyPlaintext = cipher != null && raw.trimStart().startsWith("[")
                val stored = decodeStored(raw)
                if (stored != null) {
                    runCatching { json.decodeFromString<List<StoredCookie>>(stored) }
                        .onSuccess { list ->
                            val now = System.currentTimeMillis()
                            synchronized(cookies) {
                                cookies.clear()
                                cookies.addAll(
                                    list.filter { !isExpired(it, now) }
                                        .map { it.copy(domain = it.domain.lowercase().removePrefix(".")) },
                                )
                            }
                            if (legacyPlaintext) {
                                runCatching { persistence.save(encodeStored(stored)) }
                            }
                        }
                }
            }
            loaded = true
        }
    }

    /** 持久化当前内存态（登录导入后 / 同步完成后调用）。 */
    suspend fun flush() {
        val now = System.currentTimeMillis()
        val snapshot = synchronized(cookies) {
            cookies.removeAll { isExpired(it, now) }
            cookies.toList()
        }
        persistence.save(encodeStored(json.encodeToString(snapshot)))
    }

    /**
     * 加密落盘：Keystore 不可用时回退明文，避免因加密能力异常直接丢掉会话。
     * 回退发生时下次 [ensureLoaded] 会把它当作旧明文并重新尝试加密。
     */
    private fun encodeStored(jsonText: String): String {
        val cipher = cipher ?: return jsonText
        return runCatching {
            val bytes = cipher.encrypt(jsonText.toByteArray(StandardCharsets.UTF_8))
            Base64.getEncoder().encodeToString(bytes)
        }.getOrDefault(jsonText)
    }

    private fun decodeStored(raw: String): String? {
        val cipher = cipher ?: return raw
        val decrypted = runCatching {
            val bytes = Base64.getDecoder().decode(raw)
            String(cipher.decrypt(bytes), StandardCharsets.UTF_8)
        }.getOrNull()
        if (decrypted != null) return decrypted
        return raw.takeIf { it.trimStart().startsWith("[") }
    }

    /**
     * 取消安全的落盘：即使调用方正在取消（切页/任务被终止），也把已吸收的 Set-Cookie 写完。
     * 普通 [flush] 在取消上下文中会立即抛 CancellationException，导致这次会话更新丢失。
     */
    suspend fun flushSafely() {
        withContext(NonCancellable) {
            runCatching { flush() }
        }
    }

    // ---- OkHttp CookieJar（同步内存态；持久化由显式 flush 负责）----

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val host = url.host.lowercase()
        val requestPath = url.encodedPath.ifEmpty { "/" }

        val matched = synchronized(cookies) { cookies.toList() }
            .filter { stored ->
                !isExpired(stored, now) &&
                    (!stored.secure || url.isHttps) &&
                    domainMatches(host, stored.domain, stored.hostOnly) &&
                    pathMatches(requestPath, stored.path)
            }
            // RFC6265: 最长 path 优先；同名去重保留最优匹配，避免新旧 _WEU 同时发送触发 403
            .sortedByDescending { it.path.length }
            .distinctBy { it.name }

        return matched.mapNotNull { stored ->
            runCatching {
                Cookie.Builder()
                    .name(stored.name)
                    .value(stored.value)
                    .apply {
                        val cleanDomain = stored.domain.removePrefix(".")
                        if (stored.hostOnly) {
                            hostOnlyDomain(cleanDomain)
                        } else {
                            domain(cleanDomain)
                        }
                    }
                    .path(stored.path)
                    .apply { if (stored.secure) secure() }
                    .build()
            }.getOrNull()
        }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(this.cookies) {
            for (cookie in cookies) {
                val cleanDomain = cookie.domain.lowercase().removePrefix(".")
                val cookiePath = normalizePath(cookie.path)
                // 删除同路径旧项，及同域来自 WebView 扁平导入的旧项（例如 403 changeAppRole 换发 _WEU）
                this.cookies.removeAll { existing ->
                    existing.name == cookie.name &&
                        existing.domain == cleanDomain &&
                        (existing.path == cookiePath || existing.fromWebView)
                }
                // 服务端下发已过期 Cookie 表示删除，不再重新加入
                if (cookie.persistent && cookie.expiresAt <= now) {
                    continue
                }
                this.cookies.add(
                    StoredCookie(
                        name = cookie.name,
                        value = cookie.value,
                        domain = cleanDomain,
                        path = cookiePath,
                        secure = cookie.secure,
                        expiresAtMillis = if (cookie.persistent) cookie.expiresAt else null,
                        hostOnly = cookie.hostOnly,
                        fromWebView = false,
                    ),
                )
            }
        }
    }

    private fun isExpired(stored: StoredCookie, nowMillis: Long): Boolean =
        stored.expiresAtMillis != null && stored.expiresAtMillis <= nowMillis

    private fun normalizePath(path: String): String {
        val trimmed = path.trim()
        return if (trimmed.startsWith("/")) trimmed else "/$trimmed"
    }

    private fun domainMatches(host: String, cookieDomain: String, hostOnly: Boolean): Boolean {
        val h = host.lowercase().removePrefix(".")
        val d = cookieDomain.lowercase().removePrefix(".")
        if (h.isEmpty() || d.isEmpty()) return false
        return if (hostOnly) h == d else (h == d || h.endsWith(".$d"))
    }

    private fun pathMatches(requestPath: String, cookiePath: String): Boolean {
        if (cookiePath.isEmpty() || cookiePath == "/") return true
        if (requestPath == cookiePath) return true
        val prefix = if (cookiePath.endsWith("/")) cookiePath else "$cookiePath/"
        return requestPath.startsWith(prefix)
    }

    companion object {
        const val SSO_HOST = "sso.cuc.edu.cn"

        /** 三域（登录/同步涉及的全部域，设计 §4.2）。 */
        val DOMAINS = listOf(
            "sso.cuc.edu.cn",
            "bkjw.cuc.edu.cn",
            "courses.cuc.edu.cn",
        )
    }
}

/**
 * DataStore 委托必须挂在文件作用域：每个 [preferencesDataStore] 委托对应一个 DataStore 实例，
 * 放在类里会随实例重复创建同文件 DataStore，触发 "multiple DataStores active" 崩溃。
 */
private val Context.cookieDataStore: DataStore<Preferences> by preferencesDataStore(name = "cucbell_cookies")

/** DataStore 持久化实现（App 生产环境）。 */
class DataStoreCookiePersistence(context: Context) : CookieStore.Persistence {
    private val appContext = context.applicationContext
    private val key = stringPreferencesKey("cookies_json")

    override suspend fun load(): String? = appContext.cookieDataStore.data.first()[key]

    override suspend fun save(json: String) {
        appContext.cookieDataStore.edit { prefs -> prefs[key] = json }
    }
}
