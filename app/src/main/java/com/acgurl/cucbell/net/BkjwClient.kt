package com.acgurl.cucbell.net

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

/**
 * 教务（金智 jwapp）客户端（v2.0 D11，对照引擎 bkjw.js/timetable.js 同构翻译）。
 *
 * - POST .do 表单接口 → JSON 信封校验（code=='0' / datas[key].rows / extParams）；
 * - 403 → 角色初始化三连（壳页 APPID → getAppConfig → changeAppRole）后重试；
 * - 401 / 落地 sso / loginURL / 登录 HTML → [UpstreamException.SessionExpired]，
 *   由上层引导前台 WebView 续期（设计 §4.3/D12，不在后台重放 CAS）。
 */
class BkjwClient(
    private val client: OkHttpClient,
    private val cookieStore: CookieStore? = null,
    private val origin: String = ORIGIN,
    private val ssoOrigin: String = SSO_ORIGIN,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val bkjwHost: String = runCatching { URI(origin).host }.getOrNull() ?: "bkjw.cuc.edu.cn"
    private val reloginMutex = Mutex()
    private val roleMutex = Mutex()
    private val shellHtmlByApp = ConcurrentHashMap<String, String>()
    private val roleReadyApps = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var authGeneration: Long = 0L
    @Volatile private var studentId: String? = null
    @Volatile private var currentTermCache: RawTermRow? = null

    /** 清理全部会话与学期缓存（登出、切换账号或重新登录后必须调用）。 */
    fun clearSessionCache() {
        shellHtmlByApp.clear()
        roleReadyApps.clear()
        studentId = null
        currentTermCache = null
    }

    /** 清理学期缓存（每次全量同步时拉取最新当前学期，支持跨学期切换）。 */
    fun clearTermCache() {
        currentTermCache = null
    }

    /** 教务壳页（含学号/APPID 的页面）。 */
    fun shellUrl(app: String = APP): String = "$origin/dtjwapp/sys/$app/*default/index.do"

    // ---- 学期与教学周 ----

    suspend fun currentTerm(forceRefresh: Boolean = false): RawTermRow {
        if (!forceRefresh) {
            currentTermCache?.let { return it }
        }
        val row = post<RawTermRow>(APP, "/modules/jshkcb/dqxnxq.do", emptyMap(), "dqxnxq")
            .firstOrNull()
            ?: throw UpstreamException.UpstreamFailure("无法获取当前学年学期")
        currentTermCache = row
        return row
    }

    suspend fun weekFor(termCode: String, date: String): RawWeekRow? {
        val (xn, xq) = splitTerm(termCode)
        return post<RawWeekRow>(APP, "/modules/jshkcb/dqzc.do", mapOf("XN" to xn, "XQ" to xq, "RQ" to date), "dqzc")
            .firstOrNull()
    }

    /** 学期配置（termStart = XQKSRQ，ZZC 总周数，ZJXZC 教学周数）。 */
    suspend fun termConfig(termCode: String): RawTermConfigRow? {
        val (xn, xq) = splitTerm(termCode)
        return post<RawTermConfigRow>(APP, "/modules/xskcb/cxxljc.do", mapOf("XN" to xn, "XQ" to xq), "cxxljc")
            .firstOrNull()
    }

    // ---- 学籍 ----

    suspend fun profile(studentId: String): RawProfileRow? =
        post<RawProfileRow>(APP, "/modules/xskcb/cxxsjbxx.do", mapOf("XH" to studentId), "cxxsjbxx")
            .firstOrNull()

    /** 壳页正则提取学号（对齐引擎 extractStudentId 四模式；SessionExpired 绝不吞掉）。 */
    suspend fun resolveStudentId(): String? {
        studentId?.let { return it }
        val html = try {
            fetchShell()
        } catch (expired: UpstreamException.SessionExpired) {
            throw expired
        } catch (_: Throwable) {
            return null
        }
        extractStudentId(html)?.let { studentId = it }
        return studentId
    }

    /**
     * 学籍基本信息（xjxxbg 微应用，约 260 字段，只取白名单）。
     * 敏感字段不声明、不解析；学籍照片接口 `showImageBydsForZPGL.do` 本项目不接入。
     */
    suspend fun studentStatus(): RawStudentStatusRow? =
        post<RawStudentStatusRow>(APP_PROFILE, "/modules/xsxxbgsq/cxxsjbxx.do", emptyMap(), "cxxsjbxx")
            .firstOrNull()

    // ---- 课表 ----

    suspend fun scheduleRows(termCode: String): List<RawScheduleRow> =
        post<RawScheduleRow>(APP, "/modules/xskcb/cxxszhxqkb.do", mapOf("XNXQDM" to termCode), "cxxszhxqkb")

    suspend fun periodRows(): List<RawPeriodRow> =
        post<RawPeriodRow>(APP, "/modules/jshkcb/jc.do", emptyMap(), "jc")

    suspend fun periodConfig(termCode: String): RawTermConfigRow? {
        val (xn, xq) = splitTerm(termCode)
        return post<RawTermConfigRow>(APP, "/modules/jshkcb/cxjcs.do", mapOf("XN" to xn, "XQ" to xq), "cxjcs")
            .firstOrNull()
    }

    // ---- 调停补 ----

    suspend fun adjustmentRows(termCode: String): List<RawAdjustRow> =
        post<RawAdjustRow>(
            APP,
            "/modules/xskcb/xsdkkc.do",
            mapOf("XNXQDM" to termCode, "*order" to "-SQSJ"),
            "xsdkkc",
        )

    /** 全部学年学期列表（按 DM 降序）。 */
    suspend fun allTerms(): List<RawTermRow> =
        post<RawTermRow>(APP, "/modules/jshkcb/xnxqcx.do", mapOf("*order" to "-DM"), "xnxqcx")

    /** 未排时间/地点课程（实践课、毕业设计等）。 */
    suspend fun unscheduledCourseRows(termCode: String): List<RawUnscheduledCourseRow> =
        post<RawUnscheduledCourseRow>(
            APP,
            "/modules/xskcb/xswpkc.do",
            mapOf("XNXQDM" to termCode),
            "xswpkc",
        )

    // ---- 考试安排（studentWdksapApp）----

    suspend fun examRows(termCode: String): List<RawExamRow> {
        val paramJson = buildJsonObject {
            put("XNXQDM", termCode)
            put("*order", "-KSRQ,-KSSJMS")
        }.toString()
        return post<RawExamRow>(
            APP_EXAMS,
            "/WdksapController/cxxsksap.do",
            mapOf("requestParamStr" to paramJson),
            "cxxsksap",
        )
    }

    suspend fun unscheduledExamRows(termCode: String): List<RawUnscheduledExamRow> {
        val pageSize = 100
        val all = mutableListOf<RawUnscheduledExamRow>()
        for (pageNumber in 1..10) {
            val page = postPage<RawUnscheduledExamRow>(
                APP_EXAMS,
                "/modules/wdksap/cxwapdksrw.do",
                mapOf(
                    "XNXQDM" to termCode,
                    "pageSize" to pageSize.toString(),
                    "pageNumber" to pageNumber.toString(),
                ),
                "cxwapdksrw",
            )
            all.addAll(page.rows)
            val total = page.totalSize
            if (page.rows.isEmpty() || (total != null && all.size >= total) || page.rows.size < pageSize) {
                break
            }
        }
        return all
    }

    suspend fun examSummaryRow(termCode: String): RawExamSummaryRow? =
        post<RawExamSummaryRow>(
            APP_EXAMS,
            "/modules/wdksap/cxwapdksrwtj.do",
            mapOf("XNXQDM" to termCode),
            "cxwapdksrwtj",
        ).firstOrNull()

    // ---- 成绩查询（cjcx）----

    suspend fun gradeRows(): List<RawGradeRow> {
        val pageSize = 100
        val all = mutableListOf<RawGradeRow>()
        for (pageNumber in 1..20) {
            val page = postPage<RawGradeRow>(
                APP_GRADES,
                "/modules/cjcx/xscjcx.do",
                mapOf(
                    "querySetting" to "[]",
                    "pageSize" to pageSize.toString(),
                    "pageNumber" to pageNumber.toString(),
                ),
                "xscjcx",
            )
            all.addAll(page.rows)
            val total = page.totalSize
            if (page.rows.isEmpty() || (total != null && all.size >= total) || page.rows.size < pageSize) {
                break
            }
        }
        return all
    }

    // ---- 学业完成情况与培养方案（xywccx / jwpubapp）----

    suspend fun academicProgram(): RawProgramRow? =
        post<RawProgramRow>(
            APP_PROGRESS,
            "/modules/xywccx/cxxsscfa.do",
            mapOf("SCLBDM" to "04"),
            "cxxsscfa",
        ).firstOrNull()

    suspend fun academicGroups(
        studentId: String,
        programCode: String,
        gradGradeCode: String,
        termCode: String,
    ): List<RawProgramGroupRow> =
        post<RawProgramGroupRow>(
            APP_PROGRESS,
            "/modules/xywccx/cxscfakz.do",
            mapOf(
                "XH" to studentId,
                "PYFADM" to programCode,
                "BYNJDM" to gradGradeCode,
                "SCLBDM" to "04",
                "XNXQDM" to termCode,
            ),
            "cxscfakz",
        )

    suspend fun academicSelectedCredits(
        studentId: String,
        programCode: String,
        gradGradeCode: String,
        termCode: String,
        groupType: String? = null,
        groupId: String? = null,
    ): RawGroupSelectedCreditRow? {
        val params = linkedMapOf(
            "XH" to studentId,
            "PYFADM" to programCode,
            "BYNJDM" to gradGradeCode,
            "SCLBDM" to "04",
            "XNXQDM" to termCode,
        )
        if (!groupType.isNullOrBlank()) params["KZLXDM"] = groupType
        if (!groupId.isNullOrBlank()) params["KZH"] = groupId
        return post<RawGroupSelectedCreditRow>(
            APP_PROGRESS,
            "/modules/xywccx/cxfakzyxxfgj.do",
            params,
            "cxfakzyxxfgj",
        ).firstOrNull()
    }

    suspend fun programCourses(programCode: String): List<RawProgramCourseRow> =
        post<RawProgramCourseRow>(
            APP_PUBLIC,
            "/modules/pyfa/kzkccx.do",
            mapOf("PYFADM" to programCode),
            "kzkccx",
        )

    // ---- 协议执行核心（对齐引擎 bkjw.js postApp/postOnce/selectAppRole）----

    private data class BkjwPageResult<T>(
        val rows: List<T>,
        val totalSize: Int?,
    )

    private suspend inline fun <reified T> post(
        app: String,
        path: String,
        params: Map<String, String>,
        key: String,
    ): List<T> = postPage<T>(app, path, params, key).rows

    private suspend inline fun <reified T> postPage(
        app: String,
        path: String,
        params: Map<String, String>,
        key: String,
    ): BkjwPageResult<T> {
        var roleRetried = false
        var sessionRetried = false
        while (true) {
            val genBefore = authGeneration
            val body = FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()
            val request = Request.Builder()
                .url("$origin/dtjwapp/sys/$app$path")
                .post(body)
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Accept", "application/json, text/javascript, */*; q=0.01")
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .build()
            val response = asTransport { UpstreamHttp.execute(client, request) }
            val retryMode = response.use {
                if (it.code == 401 || LoginDetection.isSsoUrl(it.request.url.toString())) {
                    if (!sessionRetried && renewSessionViaCas(app, genBefore)) {
                        return@use 1
                    }
                    throw UpstreamException.SessionExpired(
                        if (it.code == 401) "教务会话已过期" else "教务会话已过期（跳转统一认证）",
                    )
                }
                if (it.code == 403) {
                    if (!roleRetried) {
                        try {
                            ensureAppRole(app)
                            return@use 2
                        } catch (expired: UpstreamException.SessionExpired) {
                            if (!sessionRetried && renewSessionViaCas(app, genBefore)) {
                                return@use 1
                            }
                            throw expired
                        }
                    }
                    throw UpstreamException.UpstreamFailure(
                        "教务接口拒绝访问（HTTP 403），当前账号可能没有该功能的权限",
                    )
                }
                val viaSsoRedirect = hasSsoRedirectInChain(it)
                try {
                    return postOnceChecked(it, key)
                } catch (expired: UpstreamException.SessionExpired) {
                    if (!sessionRetried && renewSessionViaCas(app, genBefore)) {
                        return@use 1
                    }
                    throw expired
                } catch (other: UpstreamException.UpstreamFailure) {
                    if (!sessionRetried && viaSsoRedirect) {
                        authGeneration++
                        runCatching { cookieStore?.flush() }
                        return@use 1
                    }
                    throw other
                }
            }
            when (retryMode) {
                1 -> {
                    sessionRetried = true
                    roleRetried = false
                }
                2 -> {
                    roleRetried = true
                }
            }
        }
    }

    /** 响应体校验（引擎 postOnce 后半段：HTTP 2xx / HTML / loginURL / code / extParams 全套判定）。 */
    private suspend inline fun <reified T> postOnceChecked(response: Response, key: String): BkjwPageResult<T> {
        val text = asTransport { response.body.string() }
        val trimmed = text.trim()
        if (trimmed.startsWith("<")) {
            if (LoginDetection.isLoginHtml(trimmed)) {
                throw UpstreamException.SessionExpired("教务会话已过期（返回登录页）")
            }
            if (response.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("教务接口返回 HTTP ${response.code}")
            }
            throw UpstreamException.UpstreamFailure("教务接口返回了 HTML 页面")
        }
        if (response.code !in 200..299) {
            throw UpstreamException.UpstreamFailure("教务接口返回 HTTP ${response.code}")
        }
        if (trimmed.isEmpty()) throw UpstreamException.UpstreamFailure("教务接口返回了空响应")
        val envelope = runCatching { json.decodeFromString<BkjwEnvelope<T>>(trimmed) }
            .getOrElse { throw UpstreamException.UpstreamFailure("教务接口返回了无法解析的数据") }
        envelope.loginUrl?.let { throw UpstreamException.SessionExpired("教务会话已过期") }
        val data = envelope.datas?.get(key)
        if (envelope.code != "0") {
            val extMsg = data?.extParams?.msg?.takeIf { it.isNotBlank() }
            val envMsg = envelope.msg?.takeIf { it.isNotBlank() }
            throw UpstreamException.UpstreamFailure(extMsg ?: envMsg ?: "教务接口返回失败")
        }
        if (data == null) {
            throw UpstreamException.UpstreamFailure("教务接口返回结构异常")
        }
        data.extParams?.let { ext ->
            if (ext.code != null && ext.code != 1) {
                throw UpstreamException.UpstreamFailure(ext.msg ?: "教务接口返回失败")
            }
        }
        return BkjwPageResult(
            rows = data.rows.orEmpty(),
            totalSize = data.totalSize,
        )
    }

    /** 壳页 GET：学号/APPID 的载体，按微应用隔离缓存。 */
    private suspend fun fetchShell(app: String = APP, forceRefresh: Boolean = false): String {
        if (!forceRefresh) {
            shellHtmlByApp[app]?.let { return it }
        }
        val genBefore = authGeneration
        val request = Request.Builder().url(shellUrl(app)).get()
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        val needsCasRenew: Boolean
        val textResult = response.use {
            val finalUrl = it.request.url.toString()
            val text = asTransport { it.body.string() }
            if (it.code == 401 || it.code == 403 || LoginDetection.isSsoUrl(finalUrl) ||
                LoginDetection.isLoginHtml(text)
            ) {
                needsCasRenew = true
                null
            } else if (it.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("教务壳页返回 HTTP ${it.code}")
            } else {
                needsCasRenew = false
                extractStudentId(text)?.let { id -> studentId = id }
                shellHtmlByApp[app] = text
                text
            }
        }
        if (!needsCasRenew && textResult != null) {
            return textResult
        }
        if (renewSessionViaCas(app, genBefore)) {
            shellHtmlByApp[app]?.let { return it }
        }
        throw UpstreamException.SessionExpired("教务会话已过期（壳页落地登录页）")
    }

    private suspend fun renewSessionViaCas(app: String, genBefore: Long): Boolean {
        val store = cookieStore ?: return false
        if (!store.hasSsoToken()) return false
        return reloginMutex.withLock {
            if (authGeneration != genBefore) return@withLock true
            store.clearDomain(bkjwHost)
            shellHtmlByApp.clear()

            val encodedService = URLEncoder.encode(shellUrl(app), StandardCharsets.UTF_8.name())
            val req = Request.Builder()
                .url("$ssoOrigin/authserver/login?service=$encodedService")
                .get()
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            val resp = asTransport { UpstreamHttp.execute(client, req) }
            resp.use {
                val finalUrl = it.request.url.toString()
                val body = asTransport { it.body.string() }
                if (it.code == 401 || it.code == 403 ||
                    LoginDetection.isSsoUrl(finalUrl) ||
                    LoginDetection.isCasLoginUrl(finalUrl) ||
                    LoginDetection.isLoginHtml(body)
                ) {
                    return@withLock false
                }
                if (it.code !in 200..299) {
                    throw UpstreamException.UpstreamFailure("教务统一认证续期返回 HTTP ${it.code}")
                }
                extractStudentId(body)?.let { id -> studentId = id }
                shellHtmlByApp[app] = body
                roleReadyApps.clear()
                authGeneration++
                runCatching { store.flush() }
                true
            }
        }
    }

    private fun hasSsoRedirectInChain(response: Response): Boolean {
        var cur: Response? = response
        while (cur != null) {
            if (LoginDetection.isSsoUrl(cur.request.url.toString()) ||
                LoginDetection.isCasLoginUrl(cur.request.url.toString())
            ) {
                return true
            }
            val loc = cur.header("Location")
            if (LoginDetection.isSsoUrl(loc) || LoginDetection.isCasLoginUrl(loc)) {
                return true
            }
            cur = cur.priorResponse
        }
        return false
    }

    /**
     * 403 角色初始化三连（引擎 selectAppRole）。SessionExpired 绝不吞掉。
     * 并行同步时多个请求可能同时收到 403：加锁 + 会话内已初始化集合，避免重复切角色。
     */
    private suspend fun ensureAppRole(app: String) {
        if (app in roleReadyApps) return
        roleMutex.withLock {
            if (app in roleReadyApps) return@withLock
            initializeAppRole(app)
            roleReadyApps.add(app)
        }
    }

    private suspend fun initializeAppRole(app: String) {
        val html = fetchShell(app, forceRefresh = true)
        val appId = extractAppId(html) ?: return
        val authBase = "$origin/dtjwapp/sys/funauthapp/api"

        // 1. getAppConfig 取角色菜单
        val configRequest = Request.Builder()
            .url("$authBase/getAppConfig/$app-$appId.do")
            .get()
            .build()
        val configText = asTransport { UpstreamHttp.execute(client, configRequest) }.use { r ->
            if (r.code == 401 || LoginDetection.isSsoUrl(r.request.url.toString())) {
                throw UpstreamException.SessionExpired("教务会话已过期")
            }
            val bodyText = asTransport { r.body.string() }
            if (LoginDetection.isLoginHtml(bodyText)) {
                throw UpstreamException.SessionExpired("教务会话已过期")
            }
            if (r.code != 200) return
            bodyText
        }
        val config = runCatching { json.decodeFromString<RawAppConfig>(configText) }.getOrNull() ?: return
        val roles = config.appHeader?.dropMenu.orEmpty()
        val role = roles.firstOrNull { it.active == true } ?: roles.firstOrNull() ?: return
        val roleId = role.id ?: return

        // 2. changeAppRole 选中角色
        val roleBody = FormBody.Builder().add("selectedRoleId", roleId).build()
        val roleRequest = Request.Builder()
            .url("$authBase/changeAppRole/$app/$roleId.do")
            .post(roleBody)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .build()
        val resultText = asTransport { UpstreamHttp.execute(client, roleRequest) }.use { r ->
            if (r.code == 401 || LoginDetection.isSsoUrl(r.request.url.toString())) {
                throw UpstreamException.SessionExpired("教务会话已过期")
            }
            val bodyText = asTransport { r.body.string() }
            if (LoginDetection.isLoginHtml(bodyText)) {
                throw UpstreamException.SessionExpired("教务会话已过期")
            }
            if (r.code != 200) return
            bodyText
        }
        runCatching { json.decodeFromString<RawChangeRoleResult>(resultText) }.getOrNull()
    }

    /** 壳页正则提取学号（对齐引擎 extractStudentId 四模式；internal 供 JVM 单测）。 */
    internal fun extractStudentId(html: String): String? {
        for (pattern in STUDENT_ID_PATTERNS) {
            pattern.find(html)?.let { return it.groupValues[1] }
        }
        return null
    }

    internal fun extractAppId(html: String): String? =
        APP_ID_REGEX.find(html)?.groupValues?.get(1)

    companion object {
        // 解析热路径：每次同步都会执行，正则预编译避免重复构造
        private val STUDENT_ID_PATTERNS = listOf(
            Regex("""["']?XH["']?\s*[:=]\s*["']?(\d{6,20})""", RegexOption.IGNORE_CASE),
            Regex(
                """["']?(?:userId|studentId|studentNo|studentCode)["']?\s*[:=]\s*["']?(\d{6,20})""",
                RegexOption.IGNORE_CASE,
            ),
            Regex("""学号[：:\s]*([0-9]{6,20})"""),
            Regex("""\b(20\d{10})\b"""),
        )
        private val APP_ID_REGEX = Regex("""APPID\s*:\s*["'](\d+)["']""")
        private val TERM_CODE_REGEX = Regex("""^(\d{4})-(\d{4})-([12])$""")
        const val ORIGIN = "https://bkjw.cuc.edu.cn"
        const val SSO_ORIGIN = "https://sso.cuc.edu.cn"
        const val APP = "wdkb"
        const val APP_EXAMS = "studentWdksapApp"
        const val APP_GRADES = "cjcx"
        const val APP_PROGRESS = "xywccx"
        const val APP_PUBLIC = "jwpubapp"
        const val APP_PROFILE = "xjxxbg"

        fun splitTerm(termCode: String): Pair<String, String> {
            val match = TERM_CODE_REGEX.find(termCode)
                ?: throw UpstreamException.UpstreamFailure("学期代码格式应为 YYYY-YYYY-1 或 YYYY-YYYY-2")
            return match.groupValues[1] + "-" + match.groupValues[2] to match.groupValues[3]
        }
    }
}

/** getAppConfig 响应（角色菜单；HEADER 为上游字段名，Kotlin 侧用 SerialName 映射）。 */
@Serializable
data class RawAppConfig(
    @SerialName("HEADER") val appHeader: RawAppHeader? = null,
)

@Serializable
data class RawAppHeader(
    val dropMenu: List<RawRole>? = null,
)

@Serializable
data class RawRole(
    val id: String? = null,
    val active: Boolean? = null,
)

@Serializable
data class RawChangeRoleResult(
    val success: Boolean? = null,
)
