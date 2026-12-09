package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.LibraryNormalizer
import com.acgurl.cucbell.parsing.LibrarySeatArea
import com.acgurl.cucbell.parsing.LibrarySeatRecords
import com.acgurl.cucbell.parsing.LibrarySeatSummary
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
import java.time.LocalDate
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 图书馆座位预约系统只读客户端（https://wxlib.cuc.edu.cn/jsq，复用 CAS 会话换取 token）。
 */
class LibrarySeatClient(
    private val client: OkHttpClient,
    private val cookieStore: CookieStore? = null,
    private val origin: String = ORIGIN,
) {

    private data class SeatAuthState(
        val token: String,
        val hmacKeyPlain: String?,
    )

    private data class SeatMetaCache(
        val localDate: String,
        val buildingId: String,
        val dates: List<String>,
    )

    private data class RawPostResponse(
        val httpCode: Int,
        val finalUrl: String,
        val text: String,
        val json: JsonObject?,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val seatHost: String = runCatching { URI(origin).host }.getOrNull() ?: "wxlib.cuc.edu.cn"
    private val seatBase: String = "${origin.trimEnd('/')}/jsq"
    private val authMutex = Mutex()

    @Volatile
    private var authGeneration: Long = 0L

    @Volatile
    private var authState: SeatAuthState? = null

    @Volatile
    private var metaCache: SeatMetaCache? = null

    fun clearSessionCache() {
        authState = null
        metaCache = null
    }

    /** 一次请求拿到的全馆座位快照：汇总口径用于首页估算在馆人数，分区域口径用于座位页。 */
    data class SeatSnapshot(
        val summary: LibrarySeatSummary,
        val areas: List<LibrarySeatArea>,
    )

    /** 查询当天（或系统开放首日）全馆座位区域的实时占用汇总与分区域余座。 */
    suspend fun todaySeatSnapshot(): SeatSnapshot? {
        val todayStr = LocalDate.now().toString()
        val meta = getOrFetchMeta(todayStr) ?: return null
        val targetDate = meta.dates.firstOrNull { it == todayStr } ?: meta.dates.first()
        val encodedBuilding = encodePathSegment(meta.buildingId)
        val encodedDate = encodePathSegment(targetDate)
        val body = buildJsonObject {
            put("beginMinute", -1)
            put("currentPage", 1)
            put("endMinute", 0)
            put("floorId", "")
            put("minMinute", 0)
            put("pageSize", 100)
            put("power", false)
            put("roomType", false)
            put("sortField", "")
            put("sortType", "")
            put("windows", false)
        }
        val data = postAuthed(
            path = "/static/frontApi/res/findRoomDuration/$encodedBuilding/$encodedDate",
            body = body,
            label = "实时空座查询",
        )
        val summary = LibraryNormalizer.parseSeatAreasSummary(data) ?: return null
        return SeatSnapshot(
            summary = summary,
            areas = LibraryNormalizer.parseSeatAreas(data),
        )
    }

    /** 只要总量口径时的便捷入口（协议测试沿用）；内部仍走同一次查询。 */
    suspend fun todaySeatSummary(): LibrarySeatSummary? = todaySeatSnapshot()?.summary

    private suspend fun getOrFetchMeta(todayStr: String): SeatMetaCache? {
        metaCache?.takeIf { it.localDate == todayStr }?.let { return it }
        val data = postAuthed(
            path = "/static/frontApi/res/buildingFloorDate",
            body = buildJsonObject {},
            label = "座位楼层与日期",
        ) ?: return null
        val buildings = data["buildings"] as? JsonArray ?: return null
        val firstBuildingId = (buildings.firstOrNull() as? JsonObject)?.get("id").primitiveTextOrNull()
            ?: return null
        val dates = (data["dates"] as? JsonArray)
            ?.mapNotNull { it.primitiveTextOrNull() }
            .orEmpty()
        if (dates.isEmpty()) return null
        return SeatMetaCache(
            localDate = todayStr,
            buildingId = firstBuildingId,
            dates = dates,
        ).also { metaCache = it }
    }

    /**
     * 查询本人座位预约记录：当前生效、最近预约、历史分页与违约分页。
     *
     * 单个分栏失败（上游业务错误）不影响其它分栏，失败原因写入 [LibrarySeatRecords.sectionErrors]；
     * 统一认证失效仍会抛出 [UpstreamException.SessionExpired]。
     */
    suspend fun records(page: Int = 1, pageSize: Int = 10): LibrarySeatRecords {
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 100)
        val emptyBody = buildJsonObject {}
        authenticate(force = false, expectedGeneration = null)
        return coroutineScope {
            val currentJob = async {
                runCatching {
                    postAuthedElement("/static/frontApi/user/currentUseMake", emptyBody, "当前座位预约")
                }
            }
            val recentJob = async {
                runCatching {
                    postAuthedElement("/static/frontApi/user/lastMake", emptyBody, "最近座位预约")
                }
            }
            val historyJob = async {
                runCatching {
                    postAuthedElement(
                        "/static/frontApi/user/history/$safePage/$safeSize",
                        emptyBody,
                        "座位历史预约",
                    )
                }
            }
            val breachJob = async {
                runCatching {
                    postAuthedElement(
                        "/static/frontApi/user/breach/$safePage/$safeSize",
                        emptyBody,
                        "座位违约记录",
                    )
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

            val current = currentJob.await()
                .orSection("当前座位预约", null)
                ?.let { LibraryNormalizer.parseSeatRecord(it as? JsonObject) }
            val recent = recentJob.await()
                .orSection("最近座位预约", null)
                ?.let { LibraryNormalizer.parseSeatRecordList(it as? JsonArray) }
                .orEmpty()
            val history = historyJob.await()
                .orSection("座位历史预约", null)
                ?.let { LibraryNormalizer.parseSeatRecordPage(it as? JsonObject, safePage, safeSize) }
            val breach = breachJob.await()
                .orSection("座位违约记录", null)
                ?.let { LibraryNormalizer.parseSeatBreachPage(it as? JsonObject, safePage, safeSize) }

            LibrarySeatRecords(
                current = current,
                recent = recent,
                history = history,
                breach = breach,
                sectionErrors = errors,
            )
        }
    }

    private suspend fun postAuthed(path: String, body: JsonObject, label: String): JsonObject? =
        postAuthedElement(path, body, label) as? JsonObject

    private suspend fun postAuthedElement(path: String, body: JsonObject, label: String): JsonElement? {
        if (authState == null) {
            authenticate(force = false, expectedGeneration = null)
        }
        val genBefore = authGeneration
        val currentState = authState ?: authenticate(force = true, expectedGeneration = genBefore)
        var res = rawPost(
            path = path,
            body = body,
            token = currentState.token,
            hmacKeyPlain = currentState.hmacKeyPlain,
        )
        if (isExpiredResponse(res)) {
            val refreshedState = authenticate(force = true, expectedGeneration = genBefore)
            res = rawPost(
                path = path,
                body = body,
                token = refreshedState.token,
                hmacKeyPlain = refreshedState.hmacKeyPlain,
            )
            if (isExpiredResponse(res)) {
                authState = null
                throw UpstreamException.SessionExpired("座位预约登录态已过期，请续期或重新登录")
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

    private suspend fun authenticate(force: Boolean, expectedGeneration: Long?): SeatAuthState {
        authState?.takeIf { !force }?.let { return it }
        return authMutex.withLock {
            authState?.takeIf { !force }?.let { return@withLock it }
            if (force && expectedGeneration != null && authGeneration != expectedGeneration) {
                authState?.let { return@withLock it }
            }
            if (force) {
                authState = null
                metaCache = null
                cookieStore?.clearDomain(seatHost)
            }

            // 1. 获取系统配置与加密盐
            val sysRes = rawPost(
                path = "/static/public/cg/getSysSet/PC",
                body = buildJsonObject {},
                token = null,
                hmacKeyPlain = null,
            )
            val sysObj = sysRes.json
            val sysOk = sysRes.httpCode in 200..299 && (sysObj?.get("status").primitiveBooleanOrNull() == true)
            if (!sysOk || sysObj == null) {
                val msg = sysObj?.get("message").primitiveTextOrNull()
                throw UpstreamException.UpstreamFailure(msg ?: "读取座位预约系统配置失败")
            }
            val sysData = sysObj["data"] as? JsonObject ?: JsonObject(emptyMap())
            val vueConfig = sysData["vueConfig"] as? JsonObject ?: JsonObject(emptyMap())
            val casService = (vueConfig["CASSSERVICE"].primitiveTextOrNull() ?: "${origin.trimEnd('/')}/rem")
                .trimEnd('/')
            val vueService = vueConfig["VUESERVICE"].primitiveTextOrNull() ?: "${origin.trimEnd('/')}/jsq-v"

            // 2. CAS 跳转拿临时 token
            val encodedRedirect = URLEncoder.encode(vueService, StandardCharsets.UTF_8.name())
            val ssoUrl = "$casService/static/sso/login?redirectUrl=$encodedRedirect"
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
                    throw UpstreamException.SessionExpired("图书馆座位预约需要统一认证，请续期或重新登录")
                }
                token
            }

            // 3. 用临时 CAS token 换取座位系统业务 token
            val hmacEnabled = sysData["hmac"].primitiveIntOrNull() == 1
            val sysHmacKey = sysData["hmacKey"].primitiveTextOrNull()
            val makePrefix = sysData["makePrefix"].primitiveTextOrNull()
            val makeSuffix = sysData["makeSuffix"].primitiveTextOrNull()
            val initialHmac = if (hmacEnabled && sysHmacKey != null && makePrefix != null && makeSuffix != null) {
                runCatching { aesCbcDecryptBase64(sysHmacKey, makePrefix, makeSuffix) }
                    .getOrElse { throw UpstreamException.UpstreamFailure("座位预约初始签名密钥解密失败") }
            } else {
                null
            }

            val authBody = buildJsonObject {
                put("token", casToken)
                put("loginType", "PC")
            }
            val authRes = rawPost(
                path = "/static/public/auth/cas/${encodePathSegment(casToken)}",
                body = authBody,
                token = null,
                hmacKeyPlain = initialHmac,
            )
            if (isExpiredResponse(authRes)) {
                throw UpstreamException.SessionExpired("图书馆座位预约统一认证已过期，请续期或重新登录")
            }
            val authObj = authRes.json
            val authData = authObj?.get("data") as? JsonObject
            val bizToken = authData?.get("token").primitiveTextOrNull()
            val authOk = authRes.httpCode in 200..299 &&
                (authObj?.get("status").primitiveBooleanOrNull() == true)
            if (!authOk || bizToken.isNullOrBlank()) {
                val msg = authObj?.get("message").primitiveTextOrNull()
                throw UpstreamException.UpstreamFailure(msg ?: "座位预约换票失败")
            }

            val userInfo = authData?.get("userInfoRes") as? JsonObject
            val finalHmacCipher = userInfo?.get("hmacKey").primitiveTextOrNull() ?: sysHmacKey
            val finalHmacPlain = if (hmacEnabled && finalHmacCipher != null && makePrefix != null && makeSuffix != null) {
                runCatching { aesCbcDecryptBase64(finalHmacCipher, makePrefix, makeSuffix) }
                    .getOrElse { throw UpstreamException.UpstreamFailure("座位预约会话签名密钥解密失败") }
            } else {
                null
            }

            val newState = SeatAuthState(token = bizToken, hmacKeyPlain = finalHmacPlain)
            authState = newState
            authGeneration++
            cookieStore?.flushSafely()
            newState
        }
    }

    private suspend fun rawPost(
        path: String,
        body: JsonObject,
        token: String?,
        hmacKeyPlain: String?,
    ): RawPostResponse {
        val builder = Request.Builder()
            .url("$seatBase$path")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json, text/plain, */*")
            .header("loginType", "PC")
            .header("Referer", "${origin.trimEnd('/')}/jsq-v/")
        if (!token.isNullOrBlank()) {
            builder.header("token", token)
        }
        if (!hmacKeyPlain.isNullOrBlank()) {
            buildHmacHeaders("POST", hmacKeyPlain).forEach { (k, v) ->
                builder.header(k, v)
            }
        }
        return asTransport { UpstreamHttp.execute(client, builder.build()) }.use { resp ->
            val finalUrl = resp.request.url.toString()
            val text = asTransport { resp.body.string() }.trim()
            val obj = if (text.startsWith("{")) {
                runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            } else {
                null
            }
            RawPostResponse(
                httpCode = resp.code,
                finalUrl = finalUrl,
                text = text,
                json = obj,
            )
        }
    }

    private fun isExpiredResponse(res: RawPostResponse): Boolean {
        if (res.httpCode == 401) return true
        if (LoginDetection.isSsoUrl(res.finalUrl) || LoginDetection.isLoginHtml(res.text)) return true
        val code = res.json?.get("code").primitiveTextOrNull() ?: return false
        return code in EXPIRED_CODES
    }

    companion object {
        const val ORIGIN = "https://wxlib.cuc.edu.cn"

        private val JSON_MEDIA_TYPE = "application/json;charset=UTF-8".toMediaType()
        private val TOKEN_RE = Regex("""[?&]token=([^&#]+)""")
        private val EXPIRED_CODES = setOf("401", "20002", "20003")

        internal fun aesCbcDecryptBase64(ciphertextBase64: String, key: String, iv: String): String {
            val keyBytes = key.toByteArray(StandardCharsets.UTF_8)
            val ivBytes = iv.toByteArray(StandardCharsets.UTF_8)
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
            val decoded = Base64.getMimeDecoder().decode(ciphertextBase64.trim())
            return String(cipher.doFinal(decoded), StandardCharsets.UTF_8)
        }

        internal fun buildHmacHeaders(
            method: String,
            hmacKeyPlain: String,
            requestId: String = UUID.randomUUID().toString(),
            requestDate: String = System.currentTimeMillis().toString(),
        ): Map<String, String> {
            val payload = "seat::$requestId::$requestDate::${method.uppercase()}"
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(hmacKeyPlain.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
            val signature = mac.doFinal(payload.toByteArray(StandardCharsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            return mapOf(
                "X-request-id" to requestId,
                "X-request-date" to requestDate,
                "X-hmac-request-key" to signature,
            )
        }

        internal fun extractCasToken(url: String?): String? {
            val match = TOKEN_RE.find(url ?: return null) ?: return null
            return runCatching {
                URLDecoder.decode(match.groupValues[1], StandardCharsets.UTF_8.name())
            }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        }

        private fun encodePathSegment(raw: String): String =
            URLEncoder.encode(raw, StandardCharsets.UTF_8.name()).replace("+", "%20")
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
