package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.LmsCourseDetail
import com.acgurl.cucbell.parsing.TodoDetail
import com.acgurl.cucbell.parsing.normalizeActivityDetail
import com.acgurl.cucbell.parsing.normalizeExamDetail
import com.acgurl.cucbell.parsing.normalizeLmsBulletins
import com.acgurl.cucbell.parsing.normalizeLmsModules
import com.acgurl.cucbell.parsing.normalizeLmsScore
import com.acgurl.cucbell.parsing.normalizeLmsScoreGroups
import com.acgurl.cucbell.parsing.normalizeLmsScoreItems
import com.acgurl.cucbell.parsing.normalizeLmsVideoScore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.net.URI

/**
 * 畅课客户端（v2.0 D11，对照引擎 lms.js 翻译，覆盖待办列表与活动/考试详情）。
 *
 * 请求前先访问登录入口探测会话（GET /login?next=/user/index）：
 * CASTGC 在手时上游自动 302 免密换票（即建立畅课会话）；
 * 落地仍在登录页 → [UpstreamException.SessionExpired] → 前台 WebView 续期（设计 §4.3/D12）。
 */
class LmsClient(
    private val client: OkHttpClient,
    private val cookieStore: CookieStore? = null,
    private val origin: String = ORIGIN,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val lmsHost: String = runCatching { URI(origin).host }.getOrNull() ?: "courses.cuc.edu.cn"
    private val loginMutex = Mutex()
    @Volatile private var authGeneration: Long = 0L

    private val noRedirectClient: OkHttpClient by lazy {
        client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    @Volatile private var sessionVerified = false

    fun clearSessionCache() {
        sessionVerified = false
    }

    /** 畅课登录入口（引擎 LOGIN_URL）。 */
    fun loginEntryUrl(): String = "$origin/login?next=/user/index"

    /** 畅课活动网页入口（用于外部浏览器打开）。 */
    fun activityWebUrl(courseId: Long?, activityId: Long): String = if (courseId != null) {
        "$origin/course/$courseId/learning-activity#/$activityId"
    } else {
        "$origin/user/index"
    }

    /** 登录探测（对齐引擎 lms.login 的判定：状态码 / sso 域 / 登录 HTML / login 路径）。 */
    suspend fun ensureLogin(force: Boolean = false, expectedGeneration: Long? = null): Boolean {
        if (!force && sessionVerified) return true
        return loginMutex.withLock {
            if (!force && sessionVerified) return@withLock true
            if (force && expectedGeneration != null && authGeneration != expectedGeneration && sessionVerified) {
                return@withLock true
            }
            if (force) {
                cookieStore?.clearDomain(lmsHost)
            }
            val request = Request.Builder()
                .url(loginEntryUrl())
                .get()
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            val response = asTransport { UpstreamHttp.execute(client, request) }
            response.use {
                val finalUrl = it.request.url.toString()
                val text = asTransport { it.body.string() }
                val onLoginPage = it.code == 401 || it.code == 403 ||
                    LoginDetection.isSsoUrl(finalUrl) ||
                    LoginDetection.isLoginHtml(text) ||
                    runCatching { Regex("""/login(?:/|$)""").containsMatchIn(URI(finalUrl).path.orEmpty()) }
                        .getOrDefault(false)
                if (onLoginPage) {
                    sessionVerified = false
                    throw UpstreamException.SessionExpired("畅课会话已过期")
                }
                if (it.code != 200) {
                    throw UpstreamException.UpstreamFailure("畅课站点返回 HTTP ${it.code}")
                }
                sessionVerified = true
                authGeneration++
                cookieStore?.flushSafely()
                true
            }
        }
    }

    /** 待办列表（GET /api/todos）；如站内会话失效则重建一次再重试（对齐 lms.js request）。 */
    suspend fun todos(): RawLmsTodosResponse = decodeJson(getJson("/api/todos"))

    /** 单个学习活动详情（GET /api/activities/{activityId}）。 */
    suspend fun activity(activityId: Long): RawLmsActivity =
        decodeJson(getJson("/api/activities/$activityId"))

    /** 课程活动列表（GET /api/courses/{courseId}/activities）。 */
    suspend fun courseActivities(
        courseId: Long,
        page: Int = 1,
        pageSize: Int = 100,
    ): RawLmsActivitiesResponse =
        decodeJson(getJson("/api/courses/$courseId/activities?page=$page&page_size=$pageSize"))

    /** 课程考试列表（GET /api/courses/{courseId}/exams）。 */
    suspend fun courseExams(courseId: Long): RawLmsExamsResponse =
        decodeJson(getJson("/api/courses/$courseId/exams"))

    /* ── 课程只读扩展：我的课程 / 学期 / 成绩构成 / 公告 / 章节 ── */

    /** 我的课程（POST /api/my-courses）。 */
    suspend fun myCourses(
        page: Int = 1,
        pageSize: Int = 100,
        semesterId: Long? = null,
    ): RawLmsCoursesResponse {
        val body = buildJsonObject {
            put("page", page.coerceAtLeast(1))
            put("page_size", pageSize.coerceIn(1, 100))
            if (semesterId != null) {
                put("conditions", buildJsonObject { put("semester_id", semesterId) })
            }
        }
        return decodeJson(postJson("/api/my-courses", body))
    }

    /** 学期列表（GET /api/my-semesters-all）。 */
    suspend fun semesters(): RawLmsSemestersResponse =
        decodeJson(getJson("/api/my-semesters-all"))

    /** 课程总分（GET /api/course/{courseId}/score，注意单数 course）。 */
    suspend fun courseScore(courseId: Long): RawLmsScore =
        decodeJson(getJson("/api/course/$courseId/score"))

    /** 成绩项（GET /api/courses/{courseId}/score-items）。 */
    suspend fun scoreItems(courseId: Long): RawLmsScoreItemsResponse =
        decodeJson(getJson("/api/courses/$courseId/score-items"))

    /** 成绩分组（GET /api/courses/{courseId}/student/score-item-groups）。 */
    suspend fun scoreGroups(courseId: Long): RawLmsScoreGroupsResponse =
        decodeJson(getJson("/api/courses/$courseId/student/score-item-groups"))

    /** 视频完成度（GET /api/course/{courseId}/online-video-completeness/score，注意单数 course）。 */
    suspend fun videoScore(courseId: Long): RawLmsVideoScore =
        decodeJson(getJson("/api/course/$courseId/online-video-completeness/score"))

    /** 课程公告列表（GET /api/courses/{courseId}/bulletins）。 */
    suspend fun bulletins(courseId: Long): RawLmsBulletinsResponse =
        decodeJson(getJson("/api/courses/$courseId/bulletins"))

    /** 课程章节（GET /api/courses/{courseId}/modules）。 */
    suspend fun modules(courseId: Long): RawLmsModulesResponse =
        decodeJson(getJson("/api/courses/$courseId/modules"))

    /**
     * 聚合单门课程的成绩构成、公告与章节。
     *
     * 子项之间并行请求；单子项的上游业务失败只记入 [LmsCourseDetail.sectionErrors]，
     * 不影响其它子项。统一认证失效（[UpstreamException.SessionExpired]）与网络层异常
     * （[UpstreamException.Transport]）直接向上抛出，由调用方续期或重试。
     */
    suspend fun courseDetail(courseId: Long): LmsCourseDetail = coroutineScope {
        class Section<T>(
            val label: String,
            val value: T?,
            val error: String?,
        )

        suspend fun <T> section(label: String, block: suspend () -> T): Section<T> {
            val result = runCatching { block() }
            val err = result.exceptionOrNull()
            if (err != null) {
                if (err is CancellationException) throw err
                if (err is UpstreamException.SessionExpired || err is UpstreamException.Transport) throw err
            }
            return Section(label, result.getOrNull(), err?.message)
        }

        val scoreJob = async { section("课程总分") { courseScore(courseId) } }
        val itemsJob = async { section("成绩项") { scoreItems(courseId) } }
        val groupsJob = async { section("成绩分组") { scoreGroups(courseId) } }
        val videoJob = async { section("视频完成度") { videoScore(courseId) } }
        val bulletinsJob = async { section("课程公告") { bulletins(courseId) } }
        val modulesJob = async { section("课程章节") { modules(courseId) } }

        val score = scoreJob.await()
        val items = itemsJob.await()
        val groups = groupsJob.await()
        val video = videoJob.await()
        val bulletinList = bulletinsJob.await()
        val moduleList = modulesJob.await()
        val sections = listOf(score, items, groups, video, bulletinList, moduleList)
        val errors = sections.mapNotNull { s ->
            s.error?.let { "${s.label}：$it" } ?: if (s.value == null) "${s.label}：查询失败" else null
        }

        LmsCourseDetail(
            courseId = courseId,
            score = normalizeLmsScore(score.value),
            scoreItems = normalizeLmsScoreItems(items.value?.items),
            scoreGroups = normalizeLmsScoreGroups(groups.value?.items),
            videoScore = normalizeLmsVideoScore(video.value),
            bulletins = normalizeLmsBulletins(bulletinList.value?.bulletins),
            modules = normalizeLmsModules(moduleList.value?.modules),
            sectionErrors = errors,
        )
    }

    /**
     * 按待办条目加载详情：
     * - 考试类优先查课程考试列表，未命中再退回 /api/activities/{id}；
     * - 其他类型直接查 /api/activities/{id}，若上游业务失败则回退课程活动列表检索；
     * - SessionExpired / Transport 不吞异常，直接向上传播以便续期或重试。
     */
    suspend fun todoDetail(todoId: Long, courseId: Long?, type: String?): TodoDetail {
        if (type.equals("exam", ignoreCase = true) && courseId != null) {
            val exam = runCatching {
                courseExams(courseId).exams.orEmpty().firstOrNull { it.id == todoId }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                if (err is UpstreamException.SessionExpired || err is UpstreamException.Transport) {
                    throw err
                }
            }.getOrNull()
            if (exam != null) {
                return normalizeExamDetail(exam, todoId)
            }
        }
        return try {
            normalizeActivityDetail(activity(todoId), todoId)
        } catch (err: UpstreamException.UpstreamFailure) {
            if (courseId == null) throw err
            val fallback = runCatching {
                courseActivities(courseId).activities.orEmpty().firstOrNull { it.id == todoId }
            }.onFailure { inner ->
                if (inner is CancellationException) throw inner
                if (inner is UpstreamException.SessionExpired || inner is UpstreamException.Transport) {
                    throw inner
                }
            }.getOrNull() ?: throw err
            normalizeActivityDetail(fallback, todoId)
        }
    }

    /**
     * 获取附件的临时签名下载地址（GET /api/uploads/{uploadId}/blob，不跟随 302）。
     * 实测 TronClass 302 重定向到带 token 的 media.courses.cuc.edu.cn，外部浏览器无需 Cookie 即可下载。
     */
    suspend fun resolveUploadDownloadUrl(uploadId: Long): String {
        ensureLogin()
        val genBefore = authGeneration
        return try {
            resolveUploadOnce(uploadId)
        } catch (expired: UpstreamException.SessionExpired) {
            ensureLogin(force = true, expectedGeneration = genBefore)
            resolveUploadOnce(uploadId)
        }
    }

    private suspend fun resolveUploadOnce(uploadId: Long): String {
        val request = Request.Builder()
            .url("$origin/api/uploads/$uploadId/blob")
            .get()
            .header("Accept", "*/*")
            .build()
        val response = asTransport { UpstreamHttp.execute(noRedirectClient, request) }
        response.use {
            if (it.code == 401 || it.code == 403) {
                sessionVerified = false
                throw UpstreamException.SessionExpired("畅课会话已过期")
            }
            if (it.code in 300..399) {
                val rawLocation = it.header("Location")?.trim()
                    ?.takeIf { loc -> loc.isNotEmpty() }
                    ?: throw UpstreamException.UpstreamFailure("附件链接无效")
                val resolved = it.request.url.resolve(rawLocation)?.toString() ?: rawLocation
                val path = resolved.toHttpUrlOrNull()?.encodedPath.orEmpty()
                if (LoginDetection.isSsoUrl(resolved) ||
                    Regex("""/login(?:/|$)""").containsMatchIn(path)
                ) {
                    sessionVerified = false
                    throw UpstreamException.SessionExpired("畅课会话已过期")
                }
                return resolved
            }
            val text = asTransport { it.body.string() }
            if (LoginDetection.isSsoUrl(it.request.url.toString()) || LoginDetection.isLoginHtml(text)) {
                sessionVerified = false
                throw UpstreamException.SessionExpired("畅课会话已过期")
            }
            throw UpstreamException.UpstreamFailure("无法获取附件下载地址（HTTP ${it.code}）")
        }
    }

    private suspend fun getJson(path: String): String {
        ensureLogin()
        val genBefore = authGeneration
        return try {
            getJsonOnce(path)
        } catch (expired: UpstreamException.SessionExpired) {
            ensureLogin(force = true, expectedGeneration = genBefore)
            getJsonOnce(path)
        }
    }

    private suspend fun postJson(path: String, body: JsonObject): String {
        ensureLogin()
        val genBefore = authGeneration
        return try {
            postJsonOnce(path, body)
        } catch (expired: UpstreamException.SessionExpired) {
            ensureLogin(force = true, expectedGeneration = genBefore)
            postJsonOnce(path, body)
        }
    }

    private suspend fun postJsonOnce(path: String, body: JsonObject): String {
        val request = Request.Builder()
            .url("$origin$path")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json, text/plain, */*")
            .header("X-Requested-With", "XMLHttpRequest")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        response.use { return parseJsonResponse(it) }
    }

    private suspend fun getJsonOnce(path: String): String {
        val request = Request.Builder()
            .url("$origin$path")
            .get()
            .header("Accept", "application/json, text/plain, */*")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        response.use { return parseJsonResponse(it) }
    }

    /** 统一的响应判定：登录失效 → SessionExpired；非 2xx / 业务错误 / 非 JSON → UpstreamFailure。 */
    private suspend fun parseJsonResponse(response: Response): String {
        val finalUrl = response.request.url.toString()
        val text = asTransport { response.body.string() }
        if (response.code == 401 || response.code == 403 ||
            LoginDetection.isSsoUrl(finalUrl) ||
            LoginDetection.isLoginHtml(text)
        ) {
            sessionVerified = false
            throw UpstreamException.SessionExpired("畅课会话已过期")
        }
        val trimmed = text.trim()
        if (response.code !in 200..299) {
            val errMsg = extractJsonErrorMessage(trimmed)
            throw UpstreamException.UpstreamFailure(errMsg ?: "畅课接口返回 HTTP ${response.code}")
        }
        if (trimmed.isEmpty() || trimmed.startsWith("<")) {
            throw UpstreamException.UpstreamFailure("畅课接口返回了无法解析的数据")
        }
        extractJsonErrorMessage(trimmed)?.let { msg ->
            throw UpstreamException.UpstreamFailure(msg)
        }
        return trimmed
    }

    private inline fun <reified T> decodeJson(raw: String): T =
        runCatching { json.decodeFromString<T>(raw) }
            .getOrElse { throw UpstreamException.UpstreamFailure("畅课接口返回了无法解析的数据") }

    /** 对齐 lms.js errorMessage：检测 meta.code !== 200 / error / message。 */
    private fun extractJsonErrorMessage(raw: String): String? {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val meta = (root["meta"] as? JsonObject)
        if (meta != null) {
            val metaCode = meta["code"]?.jsonPrimitive?.content
            if (metaCode != null && metaCode != "200") {
                val respObj = root["response"] as? JsonObject
                val msg = respObj?.get("error").asNonBlankText()
                    ?: respObj?.get("message").asNonBlankText()
                    ?: root["message"].asNonBlankText()
                    ?: "接口返回 $metaCode"
                return msg
            }
        }
        val errElem = root["error"]
        if (errElem != null) {
            when (errElem) {
                is JsonPrimitive -> errElem.asNonBlankText()?.let { return it }
                is JsonObject -> {
                    val msg = errElem["message"].asNonBlankText() ?: errElem["status"].asNonBlankText()
                    if (msg != null) return msg
                }
                else -> Unit
            }
        }
        return root["message"].asNonBlankText()
    }

    private fun JsonElement?.asNonBlankText(): String? {
        val primitive = this as? JsonPrimitive ?: return null
        if (!primitive.isString) return null
        return primitive.content.trim().takeIf { it.isNotEmpty() }
    }

    companion object {
        const val ORIGIN = "https://courses.cuc.edu.cn"

        private val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()
    }
}
