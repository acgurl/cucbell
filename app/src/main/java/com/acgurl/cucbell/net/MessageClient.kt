package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.MessageApp
import com.acgurl.cucbell.parsing.MessageDetail
import com.acgurl.cucbell.parsing.MessagePage
import com.acgurl.cucbell.parsing.PortalNormalizer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * i.cuc.edu.cn 消息中心只读客户端（`/message_pocket_web`，对照引擎 message.js 翻译）：
 * - 先经 CAS 入口 `inboxController` 建立消息中心会话，再用 `/getCurrentUser` 确认；
 * - 成功码固定 `code === "0000"`，401/403 视为会话失效并重建一次；
 * - 只调用列表、应用、详情三类只读接口，不触碰已读/收藏等状态修改路由。
 */
class MessageClient(
    private val client: OkHttpClient,
    private val cookieStore: CookieStore? = null,
    private val origin: String = ORIGIN,
    private val ssoOrigin: String = SSO_ORIGIN,
) {

    private sealed interface MessageJsonResult {
        data object Unauthorized : MessageJsonResult
        data class Success(val json: JsonObject) : MessageJsonResult
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val portalHost: String = runCatching { URI(origin).host }.getOrNull() ?: "i.cuc.edu.cn"
    private val loginMutex = Mutex()

    @Volatile
    private var loginGeneration: Long = 0L

    @Volatile
    private var sessionVerified = false

    fun clearSessionCache() {
        sessionVerified = false
    }

    suspend fun apps(): List<MessageApp> {
        val data = request("/user/app", emptyMap(), "消息应用列表")
        val rows = data as? JsonArray ?: JsonArray(emptyList())
        return rows.mapNotNull { PortalNormalizer.normalizeMessageApp(it as? JsonObject) }
    }

    /**
     * 消息列表。`unreadOnly = true` 时上游只返回未读（`unread=0`）；
     * `collectedOnly = true` 时按上游约定不传 `appId`。
     */
    suspend fun messages(
        page: Int = 1,
        pageSize: Int = 20,
        appId: String? = null,
        unreadOnly: Boolean = false,
        collectedOnly: Boolean = false,
    ): MessagePage {
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val params = buildMap {
            put("current", safePage.toString())
            put("size", safeSize.toString())
            put("sendType", "-1")
            if (!collectedOnly) {
                put("appId", appId?.takeIf { it.isNotBlank() } ?: ALL_APP_ID)
            }
            if (unreadOnly) put("unread", "0")
            if (collectedOnly) put("collected", "1")
        }
        val data = request("/user/msg", params, "消息列表") as? JsonObject
            ?: throw UpstreamException.UpstreamFailure("消息列表返回了无法解析的数据")
        val rows = data["records"] as? JsonArray ?: JsonArray(emptyList())
        return MessagePage(
            appId = if (collectedOnly) null else params["appId"],
            page = data.intField("current") ?: safePage,
            pageSize = data.intField("size") ?: safeSize,
            total = data.intField("total") ?: 0,
            totalPages = data.intField("pages") ?: 0,
            unreadCount = data.intField("unreadCount") ?: 0,
            items = rows.mapNotNull { PortalNormalizer.normalizeMessageItem(it as? JsonObject) },
        )
    }

    suspend fun detail(id: String, msgId: String?, appId: String?): MessageDetail {
        val params = buildMap {
            put("id", id)
            if (!msgId.isNullOrBlank()) put("msgId", msgId)
            if (!appId.isNullOrBlank()) put("appId", appId)
        }
        val data = request("/user/msg/msgDetail", params, "消息详情") as? JsonObject
            ?: throw UpstreamException.UpstreamFailure("消息详情返回了无法解析的数据")
        return PortalNormalizer.normalizeMessageDetail(data)
            ?: throw UpstreamException.UpstreamFailure("未找到消息：$id")
    }

    /** 统一请求：确保会话 → 发请求 → 失效则重建一次 → 校验 `code === "0000"` → 返回 `data`。 */
    private suspend fun request(
        path: String,
        params: Map<String, String>,
        label: String,
    ): JsonElement {
        ensureLogin(force = false, expectedGeneration = null)
        val genBefore = loginGeneration
        var result = sendJson(path, params, label)
        if (result is MessageJsonResult.Unauthorized) {
            ensureLogin(force = true, expectedGeneration = genBefore)
            result = sendJson(path, params, label)
        }
        val payload = when (result) {
            is MessageJsonResult.Unauthorized ->
                throw UpstreamException.SessionExpired("消息中心会话已过期，请续期或重新登录")
            is MessageJsonResult.Success -> result.json
        }
        val code = (payload["code"] as? JsonPrimitive)?.contentOrNull?.trim()
        if (code != "0000") {
            val msg = (payload["msg"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: "${label}返回错误码 $code"
            throw UpstreamException.UpstreamFailure(msg)
        }
        return payload["data"] ?: JsonNull
    }

    private suspend fun ensureLogin(force: Boolean, expectedGeneration: Long?) {
        if (!force && sessionVerified) return
        loginMutex.withLock {
            if (!force && sessionVerified) return@withLock
            if (force && expectedGeneration != null && loginGeneration != expectedGeneration && sessionVerified) {
                return@withLock
            }
            if (force) {
                cookieStore?.clearDomain(portalHost)
                sessionVerified = false
            }
            loginViaCas()
            if (!currentUserAvailable()) {
                throw UpstreamException.SessionExpired("消息中心登录失败，请续期或重新登录")
            }
            sessionVerified = true
            loginGeneration++
            runCatching { cookieStore?.flush() }
        }
    }

    private suspend fun loginViaCas() {
        val gate = "$origin$MESSAGE_BASE/inboxController?lastParam=" +
            URLEncoder.encode("$origin$MESSAGE_BASE/inboxpc/pc.html#/messageDetail", StandardCharsets.UTF_8.name())
        val serviceUrl = URLEncoder.encode(gate, StandardCharsets.UTF_8.name())
        val req = Request.Builder()
            .url("$ssoOrigin/authserver/login?service=$serviceUrl")
            .get()
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()
        val resp = asTransport { UpstreamHttp.execute(client, req) }
        resp.use {
            val finalUrl = it.request.url.toString()
            val html = asTransport { it.body.string() }
            if (LoginDetection.isSsoUrl(finalUrl) || LoginDetection.isLoginHtml(html)) {
                sessionVerified = false
                throw UpstreamException.SessionExpired("统一认证会话已过期，无法建立消息中心会话")
            }
        }
    }

    private suspend fun currentUserAvailable(): Boolean {
        val result = sendJson("/getCurrentUser", emptyMap(), "消息中心当前用户")
        if (result is MessageJsonResult.Unauthorized) return false
        val payload = (result as MessageJsonResult.Success).json
        val code = (payload["code"] as? JsonPrimitive)?.contentOrNull?.trim()
        if (code != "0000") return false
        val data = payload["data"] as? JsonObject ?: return false
        return (data["userName"] as? JsonPrimitive)?.contentOrNull?.trim()?.isNotEmpty() == true
    }

    private suspend fun sendJson(
        path: String,
        params: Map<String, String>,
        label: String,
    ): MessageJsonResult {
        val query = params.entries.joinToString("&") { (k, v) ->
            "$k=" + URLEncoder.encode(v, StandardCharsets.UTF_8.name())
        }
        val url = if (query.isEmpty()) "$origin$MESSAGE_BASE$path" else "$origin$MESSAGE_BASE$path?$query"
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, req) }
        return response.use {
            val finalUrl = it.request.url.toString()
            if (it.code == 401 || it.code == 403 || LoginDetection.isSsoUrl(finalUrl)) {
                return@use MessageJsonResult.Unauthorized
            }
            val text = asTransport { it.body.string() }.trim()
            if (LoginDetection.isLoginHtml(text) || text.startsWith("<")) {
                return@use MessageJsonResult.Unauthorized
            }
            if (text.isEmpty()) {
                throw UpstreamException.UpstreamFailure("${label}返回空响应")
            }
            if (it.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("${label}返回 HTTP ${it.code}")
            }
            val obj = runCatching { json.parseToJsonElement(text).jsonObject }
                .getOrElse { throw UpstreamException.UpstreamFailure("${label}返回了非 JSON 响应") }
            MessageJsonResult.Success(obj)
        }
    }

    private fun JsonObject.intField(key: String): Int? {
        val prim = this[key] as? JsonPrimitive ?: return null
        return prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull()
    }

    companion object {
        const val ORIGIN = "https://i.cuc.edu.cn"
        const val SSO_ORIGIN = "https://sso.cuc.edu.cn"
        const val MESSAGE_BASE = "/message_pocket_web"
        const val ALL_APP_ID = "-1"
    }
}
