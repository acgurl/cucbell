package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.LibraryNormalizer
import com.acgurl.cucbell.parsing.LibrarySpaceAvailability
import com.acgurl.cucbell.parsing.LibrarySpaceBlacklistPage
import com.acgurl.cucbell.parsing.LibrarySpaceBreachPage
import com.acgurl.cucbell.parsing.LibrarySpaceRecords
import com.acgurl.cucbell.parsing.LibrarySpaceReservationPage
import com.acgurl.cucbell.parsing.LibrarySpaceRoom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * 图书馆空间预约系统只读客户端（https://rc.cuc.edu.cn/spa，复用 CAS 会话换取 token）。
 *
 * 认证协议与座位预约不同：无需 HMAC，仅用 CAS 临时 token 换取业务 token，之后统一通过
 * `Authorization: {token}` 请求头（不带 `Bearer ` 前缀）访问只读接口。
 */
class LibrarySpaceClient(
    private val client: OkHttpClient,
    private val cookieStore: CookieStore? = null,
    private val origin: String = ORIGIN,
) {

    private data class RawResponse(
        val httpCode: Int,
        val finalUrl: String,
        val text: String,
        val json: JsonObject?,
    )

    private data class Venue(
        val id: String,
        val name: String,
        val nameEn: String?,
    )

    private data class RoomType(
        val id: String,
        val name: String,
        val nameEn: String?,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val spaceHost: String = runCatching { URI(origin).host }.getOrNull() ?: "rc.cuc.edu.cn"
    private val spaceBase: String = "${origin.trimEnd('/')}/spa"
    private val authMutex = Mutex()

    @Volatile
    private var authGeneration: Long = 0L

    @Volatile
    private var authToken: String? = null

    @Volatile
    private var venuesCache: List<Venue>? = null

    fun clearSessionCache() {
        authToken = null
        venuesCache = null
    }

    /**
     * 查询本人空间预约、违约与黑名单记录。
     *
     * 三个分栏并行请求，单个分栏失败不影响其它分栏，失败原因写入
     * [LibrarySpaceRecords.sectionErrors]；统一认证失效仍抛出 [UpstreamException.SessionExpired]。
     */
    suspend fun records(page: Int = 1, pageSize: Int = 10): LibrarySpaceRecords {
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val body = buildJsonObject {
            put("currentPage", safePage)
            put("pageSize", safeSize)
        }
        authenticate()
        return coroutineScope {
            val reservationJob = async {
                runCatching {
                    requestElement("POST", "/static/api/user/getUserReservationList", body, "空间预约记录")
                }
            }
            val breachJob = async {
                runCatching {
                    requestElement("POST", "/static/api/user/getUserBreachRecordList", body, "空间违约记录")
                }
            }
            val blacklistJob = async {
                runCatching {
                    requestElement("POST", "/static/api/user/getUserBlackRecordList", body, "空间黑名单记录")
                }
            }

            val errors = mutableListOf<String>()
            fun <T> Result<T>.orSection(label: String, fallback: T): T =
                getOrElse { err ->
                    if (err is CancellationException) throw err
                    if (err is UpstreamException.SessionExpired) throw err
                    errors.add("$label：${err.message ?: "查询失败"}")
                    fallback
                }

            val reservations = reservationJob.await()
                .orSection("空间预约记录", null)
                ?.let { LibraryNormalizer.parseSpaceReservationPage(it as? JsonObject, safePage, safeSize) }
            val breach = breachJob.await()
                .orSection("空间违约记录", null)
                ?.let { LibraryNormalizer.parseSpaceBreachPage(it as? JsonObject, safePage, safeSize) }
            val blacklist = blacklistJob.await()
                .orSection("空间黑名单记录", null)
                ?.let { LibraryNormalizer.parseSpaceBlacklistPage(it as? JsonObject, safePage, safeSize) }

            LibrarySpaceRecords(
                reservations = reservations,
                breach = breach,
                blacklist = blacklist,
                sectionErrors = errors,
            )
        }
    }

    /**
     * 汇总本人可见场馆（默认图书馆）在指定日期（缺省取系统开放首日）的可预约空间。
     * 返回值为空表示系统未开放任何空间。
     */
    suspend fun availability(venueQuery: String = "图书馆", date: String? = null): LibrarySpaceAvailability? {
        val venues = venues()
        if (venues.isEmpty()) return null
        val targets = selectVenues(venues, venueQuery)
        val pairs = coroutineScope {
            targets.map { venue ->
                async { roomTypes(venue.id).map { venue to it } }
            }.map { it.await() }.flatten()
        }
        if (pairs.isEmpty()) return null
        val dates = openDates(pairs.first().first.id, pairs.first().second.id)
        val targetDate = date?.takeIf { it in dates } ?: dates.firstOrNull() ?: return null
        val rooms = coroutineScope {
            pairs.map { (venue, type) ->
                async { roomList(venue, type, targetDate) }
            }.map { it.await() }.flatten()
        }.filter { it.freeSlots.isNotEmpty() }
        return LibrarySpaceAvailability(
            date = targetDate,
            availableDates = dates,
            rooms = rooms,
        )
    }

    private suspend fun venues(): List<Venue> {
        venuesCache?.let { return it }
        val data = requestElement("GET", "/static/api/book/getVenueList?schoolId=", null, "空间场馆列表")
        val array = data as? JsonArray ?: return emptyList()
        val list = array.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"].primitiveTextOrNull() ?: return@mapNotNull null
            Venue(
                id = id,
                name = obj["name"].primitiveTextOrNull() ?: "",
                nameEn = obj["nameEn"].primitiveTextOrNull(),
            )
        }
        venuesCache = list
        return list
    }

    private suspend fun roomTypes(venueId: String): List<RoomType> {
        val path = "/static/api/book/getRoomTypeList?venueId=${encodeUrl(venueId)}"
        val data = requestElement("GET", path, null, "空间类型列表") as? JsonArray ?: return emptyList()
        return data.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"].primitiveTextOrNull() ?: return@mapNotNull null
            RoomType(
                id = id,
                name = obj["name"].primitiveTextOrNull() ?: "",
                nameEn = obj["nameEn"].primitiveTextOrNull(),
            )
        }
    }

    private suspend fun openDates(venueId: String, roomTypeId: String): List<String> {
        val path = "/static/api/book/getOpenDateList?venueId=${encodeUrl(venueId)}" +
            "&roomTypeId=${encodeUrl(roomTypeId)}"
        val data = requestElement("GET", path, null, "可预约日期") as? JsonArray ?: return emptyList()
        return data.mapNotNull { it.primitiveTextOrNull() }
    }

    private suspend fun roomList(venue: Venue, type: RoomType, date: String): List<LibrarySpaceRoom> {
        val body = buildJsonObject {
            put("venueId", venue.id)
            put("roomTypeId", type.id)
            put("selectDate", date)
            put("currentPage", 1)
            put("pageSize", 100)
        }
        val data = requestElement("POST", "/static/api/book/getRoomList", body, "${type.name.ifBlank { "空间" }}列表")
            as? JsonObject ?: return emptyList()
        val pageList = data["pageList"] as? JsonArray ?: return emptyList()
        return pageList.mapNotNull { elem ->
            LibraryNormalizer.parseSpaceRoom(
                raw = elem as? JsonObject,
                date = date,
                venueName = venue.name.takeIf { it.isNotBlank() },
                roomTypeName = type.name.takeIf { it.isNotBlank() },
            )
        }
    }

    private fun selectVenues(all: List<Venue>, query: String): List<Venue> {
        val raw = query.trim()
        if (raw.isEmpty() || raw.equals("all", ignoreCase = true) || raw == "全部") return all
        val matched = all.filter { venue ->
            venue.name.contains(raw, ignoreCase = true) ||
                venue.nameEn.orEmpty().contains(raw, ignoreCase = true) ||
                venue.id == raw
        }
        return matched.ifEmpty { all }
    }

    // ---- 认证 ----

    private suspend fun authenticate(force: Boolean = false, expectedGeneration: Long? = null): String {
        authToken?.takeIf { !force }?.let { return it }
        return authMutex.withLock {
            authToken?.takeIf { !force }?.let { return@withLock it }
            if (force && expectedGeneration != null && authGeneration != expectedGeneration) {
                authToken?.let { return@withLock it }
            }
            if (force) {
                authToken = null
                venuesCache = null
                cookieStore?.clearDomain(spaceHost)
            }

            // 1. CAS 跳转拿临时 token
            val encodedRedirect = URLEncoder.encode("${origin.trimEnd('/')}/#/login", StandardCharsets.UTF_8.name())
            val ssoUrl = "${origin.trimEnd('/')}/remote/static/sso/login?redirectUrl=$encodedRedirect"
            val ssoReq = Request.Builder()
                .url(ssoUrl)
                .get()
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            val casToken = asTransport { UpstreamHttp.execute(client, ssoReq) }.use { resp ->
                val finalUrl = resp.request.url.toString()
                val body = asTransport { resp.body.string() }
                val token = resp.request.url.queryParameter("token")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: extractCasToken(finalUrl)
                if (token.isNullOrBlank() || LoginDetection.isSsoUrl(finalUrl) || LoginDetection.isLoginHtml(body)) {
                    throw UpstreamException.SessionExpired("图书馆空间预约需要统一认证，请续期或重新登录")
                }
                token
            }

            // 2. 用临时 CAS token 换取空间系统业务 token
            val authPath = "/static/public/api/remoteCasLogin?token=${encodeUrl(casToken)}&noAuth=true"
            val authRes = rawRequest("GET", authPath, null, token = null)
            if (isExpired(authRes)) {
                throw UpstreamException.SessionExpired("图书馆空间预约统一认证已过期，请续期或重新登录")
            }
            val authObj = authRes.json
            val bizToken = (authObj?.get("data") as? JsonObject)?.get("token").primitiveTextOrNull()
            val authOk = authRes.httpCode in 200..299 &&
                (authObj?.get("status").primitiveBooleanOrNull() == true)
            if (!authOk || bizToken.isNullOrBlank()) {
                val msg = authObj?.get("message").primitiveTextOrNull()
                throw UpstreamException.UpstreamFailure(msg ?: "空间预约换票失败")
            }

            authToken = bizToken
            authGeneration++
            cookieStore?.flushSafely()
            bizToken
        }
    }

    // ---- 底层请求 ----

    private suspend fun requestElement(
        method: String,
        path: String,
        body: JsonObject?,
        label: String,
    ): JsonElement? {
        if (authToken == null) {
            authenticate()
        }
        val genBefore = authGeneration
        var token = authToken ?: authenticate(force = true, expectedGeneration = genBefore)
        var res = rawRequest(method, path, body, token)
        if (isExpired(res)) {
            token = authenticate(force = true, expectedGeneration = genBefore)
            res = rawRequest(method, path, body, token)
            if (isExpired(res)) {
                authToken = null
                throw UpstreamException.SessionExpired("图书馆空间预约登录态已过期，请续期或重新登录")
            }
        }
        if (res.httpCode !in 200..299) {
            val msg = res.json?.get("message").primitiveTextOrNull()
            throw UpstreamException.UpstreamFailure(msg ?: "${label}返回 HTTP ${res.httpCode}")
        }
        val obj = res.json
            ?: throw UpstreamException.UpstreamFailure("${label}返回了无法解析的响应")
        val status = obj["status"].primitiveBooleanOrNull() ?: false
        if (!status) {
            val msg = obj["message"].primitiveTextOrNull()
            throw UpstreamException.UpstreamFailure(msg ?: "${label}返回失败")
        }
        val data = obj["data"]
        return if (data == null || data is JsonNull) null else data
    }

    private suspend fun rawRequest(
        method: String,
        path: String,
        body: JsonObject?,
        token: String?,
    ): RawResponse {
        val builder = Request.Builder()
            .url("$spaceBase$path")
            .header("Accept", "application/json, text/plain, */*")
            .header("Referer", "${origin.trimEnd('/')}/")
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", token)
        }
        if (method.equals("POST", ignoreCase = true)) {
            builder.header("Content-Type", "application/json;charset=UTF-8")
            builder.post((body ?: JsonObject(emptyMap())).toString().toRequestBody(JSON_MEDIA_TYPE))
        } else {
            builder.get()
        }
        return asTransport { UpstreamHttp.execute(client, builder.build()) }.use { resp ->
            val finalUrl = resp.request.url.toString()
            val text = asTransport { resp.body.string() }.trim()
            val obj = if (text.startsWith("{")) {
                runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            } else {
                null
            }
            RawResponse(
                httpCode = resp.code,
                finalUrl = finalUrl,
                text = text,
                json = obj,
            )
        }
    }

    private fun isExpired(res: RawResponse): Boolean {
        if (res.httpCode == 401) return true
        if (LoginDetection.isSsoUrl(res.finalUrl) || LoginDetection.isLoginHtml(res.text)) return true
        val code = res.json?.get("code").primitiveTextOrNull() ?: return false
        return code == "401"
    }

    companion object {
        const val ORIGIN = "https://rc.cuc.edu.cn"

        private val JSON_MEDIA_TYPE = "application/json;charset=UTF-8".toMediaType()
        private val TOKEN_RE = Regex("""[?&]token=([^&#]+)""")

        internal fun extractCasToken(url: String?): String? {
            val match = TOKEN_RE.find(url ?: return null) ?: return null
            return runCatching {
                URLDecoder.decode(match.groupValues[1], StandardCharsets.UTF_8.name())
            }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        }

        private fun encodeUrl(raw: String): String =
            URLEncoder.encode(raw, StandardCharsets.UTF_8.name())
    }
}

private fun JsonElement?.primitiveTextOrNull(): String? {
    if (this == null || this is JsonNull) return null
    val prim = this as? JsonPrimitive ?: return null
    val content = prim.contentOrNull?.trim() ?: return null
    return content.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

private fun JsonElement?.primitiveIntOrNull(): Int? {
    if (this == null || this is JsonNull) return null
    val prim = this as? JsonPrimitive ?: return null
    return prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull()
}

private fun JsonElement?.primitiveBooleanOrNull(): Boolean? {
    if (this == null || this is JsonNull) return null
    val prim = this as? JsonPrimitive ?: return null
    return prim.booleanOrNull ?: when (prim.contentOrNull?.trim()?.lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }
}
