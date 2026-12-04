package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.ClassroomBuilding
import com.acgurl.cucbell.parsing.ClassroomCalendar
import com.acgurl.cucbell.parsing.ClassroomNormalizer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * 空闲教室预约系统客户端（https://workflow.cuc.edu.cn/reservation，CAS 免密接入）。
 */
class ClassroomClient(
    private val client: OkHttpClient,
    private val cookieStore: CookieStore? = null,
    private val origin: String = ORIGIN,
) {

    private sealed interface ClassroomJsonResult {
        data object Unauthorized : ClassroomJsonResult
        data class Success(val d: JsonObject?) : ClassroomJsonResult
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val classroomHost: String = runCatching { URI(origin).host }.getOrNull() ?: "workflow.cuc.edu.cn"
    private val loginMutex = Mutex()

    @Volatile
    private var authGeneration: Long = 0L

    @Volatile
    private var sessionVerified = false

    fun clearSessionCache() {
        sessionVerified = false
    }

    suspend fun ensureLogin(force: Boolean = false, expectedGeneration: Long? = null) {
        if (!force && sessionVerified) return
        loginMutex.withLock {
            if (!force && sessionVerified) return@withLock
            if (force && expectedGeneration != null && authGeneration != expectedGeneration && sessionVerified) {
                return@withLock
            }
            if (force) {
                cookieStore?.clearDomain(classroomHost)
            }
            val redirectUrl = URLEncoder.encode(
                "$origin/fe/site/special/special?id=$TOPIC_ID",
                StandardCharsets.UTF_8.name(),
            )
            val req = Request.Builder()
                .url("$origin/api/login/main?redirect_url=$redirectUrl")
                .get()
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            val resp = asTransport { UpstreamHttp.execute(client, req) }
            resp.use {
                val finalUrl = it.request.url.toString()
                val body = asTransport { it.body.string() }
                if (it.code == 401 || it.code == 403 ||
                    LoginDetection.isSsoUrl(finalUrl) ||
                    LoginDetection.isLoginHtml(body)
                ) {
                    sessionVerified = false
                    throw UpstreamException.SessionExpired("空闲教室会话已过期，请续期或重新登录")
                }
                if (it.code !in 200..299) {
                    sessionVerified = false
                    throw UpstreamException.UpstreamFailure("空闲教室登录入口返回 HTTP ${it.code}")
                }
                sessionVerified = true
                authGeneration++
                runCatching { cookieStore?.flush() }
            }
        }
    }

    suspend fun buildings(): List<ClassroomBuilding> {
        val d = getReservationJson("/api/topic/resource-list?id=$TOPIC_ID&page=1&perpage=100", "教学楼列表")
        return ClassroomNormalizer.parseBuildings(d)
    }

    suspend fun calendar(groupId: String, date: String): ClassroomCalendar {
        val cleanGroupId = groupId.trim()
        require(cleanGroupId.isNotEmpty()) { "请选择教学楼" }
        val dateJson = buildJsonObject {
            put("start_date", date)
            put("end_date", date)
        }.toString()
        val encodedGroup = URLEncoder.encode(cleanGroupId, StandardCharsets.UTF_8.name())
        val encodedDate = URLEncoder.encode(dateJson, StandardCharsets.UTF_8.name())
        val d = getReservationJson(
            "/site/batch/calendar?id=$encodedGroup&date=$encodedDate",
            "教室借用日历",
        )
        return ClassroomNormalizer.parseCalendar(cleanGroupId, date, d)
    }

    private suspend fun getReservationJson(path: String, label: String): JsonObject? {
        ensureLogin()
        val genBefore = authGeneration
        var result = getOnce(path, label)
        if (result is ClassroomJsonResult.Unauthorized) {
            ensureLogin(force = true, expectedGeneration = genBefore)
            result = getOnce(path, label)
        }
        return when (result) {
            is ClassroomJsonResult.Unauthorized -> {
                sessionVerified = false
                throw UpstreamException.SessionExpired("空闲教室会话已过期，请续期或重新登录")
            }
            is ClassroomJsonResult.Success -> result.d
        }
    }

    private suspend fun getOnce(path: String, label: String): ClassroomJsonResult {
        val request = Request.Builder()
            .url("$origin$path")
            .get()
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("X-Requested-With", "XMLHttpRequest")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        return response.use {
            val finalUrl = it.request.url.toString()
            if (it.code == 401 || it.code == 403 || LoginDetection.isSsoUrl(finalUrl)) {
                return@use ClassroomJsonResult.Unauthorized
            }
            val text = asTransport { it.body.string() }.trim()
            if (LoginDetection.isLoginHtml(text) || text.startsWith("<")) {
                return@use ClassroomJsonResult.Unauthorized
            }
            if (text.isEmpty()) {
                throw UpstreamException.UpstreamFailure("${label}返回空响应")
            }
            if (it.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("${label}返回 HTTP ${it.code}")
            }
            val obj = runCatching { json.parseToJsonElement(text).jsonObject }
                .getOrElse { throw UpstreamException.UpstreamFailure("${label}返回了非 JSON 响应") }
            val code = (obj["e"] as? JsonPrimitive)?.contentOrNull?.trim()
            if (code == "UN_AUTH") {
                return@use ClassroomJsonResult.Unauthorized
            }
            if (code != null && code != "OK") {
                val msg = (obj["m"] as? JsonPrimitive)?.contentOrNull?.trim()
                    ?.takeIf { m -> m.isNotEmpty() }
                    ?: "${label}返回状态 $code"
                throw UpstreamException.UpstreamFailure(msg)
            }
            ClassroomJsonResult.Success(obj["d"] as? JsonObject)
        }
    }

    companion object {
        const val ORIGIN = "https://workflow.cuc.edu.cn/reservation"
        const val TOPIC_ID = 33
    }
}
