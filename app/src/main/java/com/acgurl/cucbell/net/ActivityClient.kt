package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.ActivityCalendarEvent
import com.acgurl.cucbell.parsing.ActivityCategory
import com.acgurl.cucbell.parsing.ActivityDetail
import com.acgurl.cucbell.parsing.ActivityFavorite
import com.acgurl.cucbell.parsing.ActivityHome
import com.acgurl.cucbell.parsing.ActivityNormalizer
import com.acgurl.cucbell.parsing.ActivityPage
import com.acgurl.cucbell.parsing.ActivityRegistration
import com.acgurl.cucbell.parsing.ActivitySummary
import com.acgurl.cucbell.parsing.ActivityTicket
import com.acgurl.cucbell.util.catchingNonCancellation
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * 校园活动平台只读客户端（`apps.cuc.edu.cn`，对照 cuc-cli `apps-portal.js` + `activity.js`）。
 *
 * 认证链：已有 `sso.cuc.edu.cn` 会话 → 取一次性 CAS ticket → 换 `access` / `refresh` JWT。
 * 业务请求头固定为 `Authorization: JWT <access>`，成功码 `code === 2000`。
 * JWT 只保存在内存中；进程重启后重新换票，不额外持久化凭证。
 *
 * 仅调用列表、详情、分类、我的报名/想看/票券、日历等只读接口；
 * 报名、取消、收藏、签到等写操作全部交给官方网页。
 */
class ActivityClient(
    private val client: OkHttpClient,
    private val cookieStore: CookieStore? = null,
    private val origin: String = ORIGIN,
    private val ssoOrigin: String = SSO_ORIGIN,
) {

    private sealed interface ActivityJsonResult {
        data object Unauthorized : ActivityJsonResult
        data class Envelope(val payload: JsonObject) : ActivityJsonResult
    }

    private data class Tokens(
        val access: String,
        val refresh: String?,
        val accessExpiresAt: Long?,
        val obtainedAt: Long,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** CAS 换票必须拿到未跟随的 302，因此单独派生一个不跟随重定向的客户端。 */
    private val casClient: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val tokenMutex = Mutex()

    @Volatile
    private var tokens: Tokens? = null

    @Volatile
    private var tokenGeneration: Long = 0L

    private val loginService: String = "$origin/login"
    private val baseUrl: String = "$origin$PORTAL_BASE"

    fun clearSessionCache() {
        tokens = null
        tokenGeneration++
    }

    // ---------------------------------------------------------------- 只读接口

    suspend fun home(): ActivityHome {
        val data = request("home/", emptyMap(), "活动首页")["data"] as? JsonObject
        return ActivityHome(
            stats = ActivityNormalizer.normalizeActivityStats(data?.get("stats") as? JsonObject),
            featured = data.arrayObjects("featured").map(ActivityNormalizer::normalizeActivity),
            upcoming = data.arrayObjects("upcoming").map(ActivityNormalizer::normalizeActivity),
            ongoing = data.arrayObjects("ongoing").map(ActivityNormalizer::normalizeActivity),
            categories = data.arrayObjects("categories").map(ActivityNormalizer::normalizeActivityCategory),
        )
    }

    suspend fun activities(
        page: Int = 1,
        pageSize: Int = 20,
        search: String? = null,
        categoryId: Long? = null,
        time: String? = null,
        semester: String? = null,
    ): ActivityPage {
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 50)
        val params = buildMap {
            put("page", safePage.toString())
            put("limit", safeSize.toString())
            search?.trim()?.takeIf { it.isNotEmpty() }?.let { put("search", it) }
            categoryId?.let { put("category", it.toString()) }
            time?.trim()?.takeIf { it.isNotEmpty() }?.let { put("time", it) }
            semester?.trim()?.takeIf { it.isNotEmpty() }?.let { put("semester", it) }
        }
        val payload = request("", params, "活动列表")
        val total = payload.int("total") ?: 0
        return ActivityPage(
            page = safePage,
            pageSize = safeSize,
            total = total,
            items = payload.arrayObjects("data").map(ActivityNormalizer::normalizeActivity),
        )
    }

    suspend fun detail(id: Long): ActivityDetail {
        val payload = request("$id/", emptyMap(), "活动详情")
        val data = payload["data"] as? JsonObject
            ?: throw UpstreamException.UpstreamFailure("未找到活动：$id")
        return ActivityNormalizer.normalizeActivityDetail(data)
    }

    suspend fun categories(): List<ActivityCategory> =
        request("categories/", emptyMap(), "活动分类")
            .arrayObjects("data")
            .map(ActivityNormalizer::normalizeActivityCategory)

    suspend fun myRegistrations(): List<ActivityRegistration> =
        fetchAllPages("my/registrations/", emptyMap())
            .map(ActivityNormalizer::normalizeActivityRegistration)

    suspend fun favorites(): List<ActivityFavorite> =
        fetchAllPages("my/favorites/", emptyMap())
            .map(ActivityNormalizer::normalizeActivityFavorite)

    suspend fun tickets(): List<ActivityTicket> =
        request("my/tickets/", emptyMap(), "我的票券")
            .arrayObjects("data")
            .map(ActivityNormalizer::normalizeActivityTicket)

    suspend fun calendar(startDate: String, endDate: String): List<ActivityCalendarEvent> {
        val params = mapOf("start_date" to startDate, "end_date" to endDate)
        return request("calendar/", params, "活动日历")
            .arrayObjects("data")
            .map(ActivityNormalizer::normalizeActivityCalendarEvent)
            .sortedBy { it.startTime.orEmpty() }
    }

    fun activityWebUrl(id: Long?): String? =
        id?.let { "${ActivityNormalizer.ACTIVITY_APP}/activity/$it" }

    // ---------------------------------------------------------------- 请求与鉴权

    private suspend fun request(
        path: String,
        params: Map<String, String>,
        label: String,
    ): JsonObject {
        var token = ensureTokens()
        var generation = tokenGeneration
        var result = send(token.access, path, params, label)

        if (result is ActivityJsonResult.Unauthorized) {
            token = renewTokens(generation)
            result = send(token.access, path, params, label)
        }

        val payload = when (result) {
            is ActivityJsonResult.Unauthorized ->
                throw UpstreamException.SessionExpired("活动平台登录已过期，请续期或重新登录")
            is ActivityJsonResult.Envelope -> result.payload
        }

        val code = payload.int("code")
        if (code != SUCCESS_CODE) {
            if (code == 401 || (code == 4000 && isAuthMessage(payload.string("msg")))) {
                throw UpstreamException.SessionExpired("活动平台登录已过期，请续期或重新登录")
            }
            val message = payload.string("msg")?.takeIf { it.isNotEmpty() }
                ?: "$label 返回错误码 $code"
            throw UpstreamException.UpstreamFailure(message)
        }
        return payload
    }

    private suspend fun send(
        access: String,
        path: String,
        params: Map<String, String>,
        label: String,
    ): ActivityJsonResult {
        val request = Request.Builder()
            .url(buildUrl(path, params))
            .get()
            .header("Accept", "application/json")
            .header("Authorization", "JWT $access")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        return response.use {
            if (it.code == 401 || it.code == 403 || LoginDetection.isSsoUrl(it.request.url.toString())) {
                return@use ActivityJsonResult.Unauthorized
            }
            val text = asTransport { it.body.string() }.trim()
            if (text.startsWith("<")) {
                return@use ActivityJsonResult.Unauthorized
            }
            if (text.isEmpty()) {
                throw UpstreamException.UpstreamFailure("$label 返回空响应")
            }
            if (it.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("$label 返回 HTTP ${it.code}")
            }
            val payload = runCatching { json.parseToJsonElement(text).jsonObject }
                .getOrElse { throw UpstreamException.UpstreamFailure("$label 返回了非 JSON 响应") }

            val code = payload.int("code")
            if (code == 401 || (code == 4000 && isAuthMessage(payload.string("msg")))) {
                ActivityJsonResult.Unauthorized
            } else {
                ActivityJsonResult.Envelope(payload)
            }
        }
    }

    private fun buildUrl(path: String, params: Map<String, String>): String {
        val url = "$baseUrl$path".toHttpUrlOrNull()
            ?: throw UpstreamException.UpstreamFailure("活动平台地址无效")
        val builder = url.newBuilder()
        params.forEach { (key, value) ->
            if (value.isNotBlank()) builder.addQueryParameter(key, value)
        }
        return builder.build().toString()
    }

    private suspend fun fetchAllPages(
        path: String,
        extra: Map<String, String>,
    ): List<JsonObject> {
        val rows = mutableListOf<JsonObject>()
        var total = 0
        var page = 1
        while (page <= MAX_PAGES) {
            val params = buildMap {
                putAll(extra)
                put("page", page.toString())
                put("limit", PAGE_SIZE.toString())
            }
            val payload = request(path, params, "我的活动")
            total = payload.int("total") ?: rows.size
            val items = payload.arrayObjects("data")
            rows += items
            if (items.isEmpty() || rows.size >= total || items.size < PAGE_SIZE) break
            page++
        }
        return rows
    }

    private suspend fun ensureTokens(): Tokens {
        tokens?.takeIf(::isFresh)?.let { return it }
        return tokenMutex.withLock {
            tokens?.takeIf(::isFresh)?.let { return@withLock it }
            renewTokensLocked()
        }
    }

    private suspend fun renewTokens(observedGeneration: Long): Tokens = tokenMutex.withLock {
        val current = tokens
        if (tokenGeneration != observedGeneration && current != null && isFresh(current)) {
            return@withLock current
        }
        renewTokensLocked()
    }

    private suspend fun renewTokensLocked(): Tokens {
        val current = tokens
        if (current?.refresh != null && isRefreshUsable(current)) {
            refreshAccess(current.refresh)?.let { refreshed ->
                val next = Tokens(
                    access = refreshed.first,
                    refresh = refreshed.second ?: current.refresh,
                    accessExpiresAt = jwtExpiryMillis(refreshed.first),
                    obtainedAt = System.currentTimeMillis(),
                )
                tokens = next
                tokenGeneration++
                return next
            }
        }
        val acquired = acquireViaCas()
        tokens = acquired
        tokenGeneration++
        return acquired
    }

    /** 优先用 refresh 续期；refresh 不可用或失败时回统一认证换新票据。 */
    private suspend fun refreshAccess(refresh: String): Pair<String, String?>? = catchingNonCancellation {
        val request = Request.Builder()
            .url("$origin$TOKEN_REFRESH_PATH")
            .post(jsonBody(buildString {
                append("{\"refresh\":")
                append(JsonPrimitive(refresh).toString())
                append('}')
            }))
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("Origin", origin)
            .header("Referer", loginService)
            .build()
        val response = UpstreamHttp.execute(client, request)
        response.use {
            if (it.code !in 200..299) return@catchingNonCancellation null
            val payload = json.parseToJsonElement(it.body.string()).jsonObject
            val access = payload.string("access")?.takeIf { value -> value.isNotEmpty() }
                ?: return@catchingNonCancellation null
            access to payload.string("refresh")
        }
    }.getOrNull()

    private suspend fun acquireViaCas(): Tokens {
        val service = URLEncoder.encode(loginService, StandardCharsets.UTF_8.name())
        val casRequest = Request.Builder()
            .url("$ssoOrigin/authserver/login?service=$service")
            .get()
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()

        val location = asTransport { UpstreamHttp.execute(casClient, casRequest) }.use { response ->
            val redirect = response.header("Location")
            if (response.isRedirect && redirect != null) {
                redirect
            } else {
                val html = asTransport { response.body.string() }
                if (LoginDetection.isLoginHtml(html) || response.code == 200) {
                    throw UpstreamException.SessionExpired("统一认证会话已过期，无法建立活动平台会话")
                }
                throw UpstreamException.UpstreamFailure("统一认证未返回活动平台票据（HTTP ${response.code}）")
            }
        }

        val ticket = casRequest.url.resolve(location)?.queryParameter("ticket")
            ?.takeIf { it.isNotBlank() }
            ?: throw UpstreamException.SessionExpired("统一认证未返回活动平台票据，请续期或重新登录")

        val exchangeBody = jsonBody(buildString {
            append("{\"ticket\":")
            append(JsonPrimitive(ticket).toString())
            append(",\"service\":")
            append(JsonPrimitive(loginService).toString())
            append('}')
        })
        val exchangeRequest = Request.Builder()
            .url("$origin$CAS_EXCHANGE_PATH")
            .post(exchangeBody)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("Origin", origin)
            .header("Referer", loginService)
            .build()

        val payload = asTransport { UpstreamHttp.execute(client, exchangeRequest) }.use { response ->
            val text = asTransport { response.body.string() }.trim()
            if (response.code !in 200..299 || text.isEmpty()) {
                throw UpstreamException.UpstreamFailure("活动平台登录失败（HTTP ${response.code}）")
            }
            runCatching { json.parseToJsonElement(text).jsonObject }
                .getOrElse { throw UpstreamException.UpstreamFailure("活动平台登录响应无法解析") }
        }

        val data = payload["data"] as? JsonObject
        val access = data?.string("access")?.takeIf { it.isNotEmpty() }
            ?: throw UpstreamException.UpstreamFailure(
                payload.string("msg")?.takeIf { it.isNotEmpty() } ?: "活动平台登录失败",
            )

        cookieStore?.flushSafely()
        return Tokens(
            access = access,
            refresh = data.string("refresh"),
            accessExpiresAt = jwtExpiryMillis(access),
            obtainedAt = System.currentTimeMillis(),
        )
    }

    private fun isFresh(token: Tokens): Boolean {
        val expiresAt = token.accessExpiresAt ?: (token.obtainedAt + UNKNOWN_EXPIRY_WINDOW)
        return expiresAt - TOKEN_SKEW_MILLIS > System.currentTimeMillis()
    }

    private fun isRefreshUsable(token: Tokens): Boolean {
        val expiresAt = jwtExpiryMillis(token.refresh) ?: return true
        return expiresAt - TOKEN_SKEW_MILLIS > System.currentTimeMillis()
    }

    private fun jwtExpiryMillis(token: String?): Long? {
        val payload = token?.split('.')?.getOrNull(1) ?: return null
        val padded = payload + "=".repeat((4 - payload.length % 4) % 4)
        val decoded = runCatching {
            String(Base64.getUrlDecoder().decode(padded), StandardCharsets.UTF_8)
        }.getOrNull() ?: return null
        val exp = runCatching {
            (json.parseToJsonElement(decoded).jsonObject["exp"] as? JsonPrimitive)
                ?.contentOrNull?.toLongOrNull()
        }.getOrNull() ?: return null
        return exp * 1000L
    }

    private fun isAuthMessage(message: String?): Boolean =
        message != null && AUTH_MESSAGE_REGEX.containsMatchIn(message)

    private fun jsonBody(value: String) = value.toRequestBody(JSON_MEDIA_TYPE)

    companion object {
        const val ORIGIN = "https://apps.cuc.edu.cn"
        const val SSO_ORIGIN = "https://sso.cuc.edu.cn"
        const val PORTAL_BASE = "/api/activity/portal/"
        const val CAS_EXCHANGE_PATH = "/api/system/cas/login/"
        const val TOKEN_REFRESH_PATH = "/api/token/refresh/"

        private const val SUCCESS_CODE = 2000
        private const val PAGE_SIZE = 50
        private const val MAX_PAGES = 20
        private const val TOKEN_SKEW_MILLIS = 60_000L
        private const val UNKNOWN_EXPIRY_WINDOW = 10L * 60_000L
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val AUTH_MESSAGE_REGEX = Regex("身份|登录|认证|token", RegexOption.IGNORE_CASE)
    }
}

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toDoubleOrNull()?.toInt()

private fun JsonObject?.arrayObjects(key: String): List<JsonObject> =
    (this?.get(key) as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()