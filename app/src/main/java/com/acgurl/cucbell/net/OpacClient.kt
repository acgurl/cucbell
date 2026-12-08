package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.OpacBookDetail
import com.acgurl.cucbell.parsing.OpacBorrowPage
import com.acgurl.cucbell.parsing.OpacBorrowTrendPoint
import com.acgurl.cucbell.parsing.OpacNormalizer
import com.acgurl.cucbell.parsing.OpacSearchResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * 图书馆 OPAC 只读客户端（https://lib.cuc.edu.cn，汇文书刊检索系统）。
 *
 * - 检索与书目详情只需要 WAF Cookie（`wengine_new_ticket` + `JSESSIONID`）；
 * - 「我的借阅」还需要读者登录：带统一认证 Cookie 请求 `caslogin.html`，
 *   OkHttp 的 HTTPS 重定向纠正会把 http 回跳升级为 https，票据消费后服务端在
 *   同一 `JSESSIONID` 上标记读者会话；
 * - WAF 人机检测无法原生完成，由前台 WebView 过一次挑战后把 Cookie 导入 CookieStore。
 */
class OpacClient(
    private val client: OkHttpClient,
    private val cookieStore: CookieStore? = null,
    private val origin: String = ORIGIN,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val opacHost: String = runCatching { URI(origin).host }.getOrNull() ?: HOST
    private val readerMutex = Mutex()

    @Volatile
    private var readerVerified = false

    fun clearSessionCache() {
        readerVerified = false
    }

    suspend fun search(
        keyword: String,
        solrType: String = "TEXTALL",
        pageNo: Int = 1,
        pageSize: Int = 10,
    ): OpacSearchResult {
        val cleanKeyword = keyword.trim()
        require(cleanKeyword.isNotEmpty()) { "请输入检索关键词" }
        val safePage = pageNo.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 20)
        val form = FormBody.Builder()
            .add("keyword", cleanKeyword)
            .add("solrType", solrType)
            .add("pageNo", safePage.toString())
            .add("pageSize", safeSize.toString())
            .add("xiaoqu", "")
            .add("classSearch", "0")
            .add("word_publisher_facet", "")
            .add("type_publisher_facet", "")
            .add("word_subject_facet", "")
            .add("type_subject_facet", "")
            .add("word_classno_facet", "")
            .add("type_classno_facet", "")
            .add("word_material_facet", "")
            .add("type_material_facet", "")
            .add("limit_publisher_facet", "")
            .add("limit_subject_facet", "")
            .add("limit_classno_facet", "")
            .add("limit_material_facet", "")
            .add("searchPrecision", "")
            .add("sort", "")
            .build()
        val request = Request.Builder()
            .url("$origin/search-full-result.json")
            .post(form)
            .header("Accept", "application/json, text/plain, */*")
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "$origin/search-full-result1.html")
            .build()
        val obj = readJson(request, "馆藏检索")
        val result = obj["result"] as? JsonObject
        val code = result?.get("code").asIntOrNull() ?: -1
        if (code != 0) {
            val msg = result?.get("msg").asTextOrNull()?.takeIf { it.isNotEmpty() } ?: "馆藏检索失败"
            throw UpstreamException.UpstreamFailure(msg)
        }
        return OpacNormalizer.parseSearch(
            root = obj,
            keyword = cleanKeyword,
            solrType = solrType,
            fallbackPage = safePage,
        )
    }

    suspend fun detail(recCtrlId: String, fallbackTitle: String? = null): OpacBookDetail {
        val cleanId = recCtrlId.trim()
        require(cleanId.isNotEmpty()) { "缺少书目 ID" }
        val encoded = URLEncoder.encode(cleanId, StandardCharsets.UTF_8.name())
        val request = Request.Builder()
            .url("$origin/bookInfo_$encoded.html")
            .get()
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Referer", "$origin/search-full-result1.html")
            .build()
        val html = readText(request, "书目详情")
        if (!html.contains("<html", ignoreCase = true) && !html.contains("<h3", ignoreCase = true)) {
            throw UpstreamException.UpstreamFailure("书目详情返回了无法解析的页面")
        }
        val detail = OpacNormalizer.parseDetail(cleanId, html, fallbackTitle)
        // 借阅趋势是补充信息：失败不拖垮详情，按空趋势降级（设计 §10 单源降级）
        val trend = try {
            borrowTrend(cleanId)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            emptyList()
        }
        return detail.copy(borrowTrend = trend)
    }

    /** 年度借阅趋势（`/bookBorrow.json?bookid=...`，只读）。 */
    suspend fun borrowTrend(recCtrlId: String): List<OpacBorrowTrendPoint> {
        val cleanId = recCtrlId.trim()
        require(cleanId.isNotEmpty()) { "缺少书目 ID" }
        val encoded = URLEncoder.encode(cleanId, StandardCharsets.UTF_8.name())
        val request = Request.Builder()
            .url("$origin/bookBorrow.json?bookid=$encoded")
            .get()
            .header("Accept", "application/json, text/plain, */*")
            .header("Referer", "$origin/search-full-result1.html")
            .build()
        val obj = readJson(request, "借阅趋势")
        val result = obj["result"] as? JsonObject
        val code = result?.get("code").asIntOrNull() ?: -1
        if (code != 0) {
            val msg = result?.get("msg").asTextOrNull()?.takeIf { it.isNotEmpty() }
                ?: "借阅趋势查询失败"
            throw UpstreamException.UpstreamFailure(msg)
        }
        return OpacNormalizer.parseBorrowTrend(obj)
    }

    suspend fun borrowInfo(pageNo: Int = 1, pageSize: Int = 10): OpacBorrowPage =
        borrowPage(
            path = "/reader-borrowinfo.json",
            refererPath = "/reader-borrowinfo.html",
            label = "我的借阅",
            pageNo = pageNo,
            pageSize = pageSize,
        )

    /** 借阅历史（`/reader-history.json`，只读）。 */
    suspend fun borrowHistory(pageNo: Int = 1, pageSize: Int = 10): OpacBorrowPage =
        borrowPage(
            path = "/reader-history.json",
            refererPath = "/reader-history.html",
            label = "借阅历史",
            pageNo = pageNo,
            pageSize = pageSize,
        )

    private suspend fun borrowPage(
        path: String,
        refererPath: String,
        label: String,
        pageNo: Int,
        pageSize: Int,
    ): OpacBorrowPage {
        val safePage = pageNo.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 20)
        ensureReaderLogin()
        val form = FormBody.Builder()
            .add("pageNo", safePage.toString())
            .add("pageSize", safeSize.toString())
            .build()
        val request = Request.Builder()
            .url("$origin$path")
            .post(form)
            .header("Accept", "application/json, text/plain, */*")
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "$origin$refererPath")
            .build()
        val obj = try {
            readJson(request, label)
        } catch (error: UpstreamException.OpacVerificationRequired) {
            readerVerified = false
            throw error
        }
        val result = obj["result"] as? JsonObject
        val code = result?.get("code").asIntOrNull() ?: -1
        if (code != 0) {
            readerVerified = false
            throw UpstreamException.OpacVerificationRequired("图书馆读者登录已失效，请重新验证")
        }
        return OpacNormalizer.parseBorrowPage(obj, safePage)
    }

    /**
     * 使用 CookieStore 中的统一认证 Cookie 完成图书馆读者登录。
     * 统一认证缺 CASTGC / 设备指纹时，退回前台重新登录。
     */
    suspend fun ensureReaderLogin() {
        if (readerVerified) return
        readerMutex.withLock {
            if (readerVerified) return@withLock
            val request = Request.Builder()
                .url("$origin/caslogin.html")
                .get()
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Referer", "$origin/")
                .build()
            val response = asTransport { UpstreamHttp.execute(client, request) }
            response.use {
                val finalUrl = it.request.url.toString()
                val body = asTransport { it.body.string() }
                if (OpacNormalizer.isWafHtml(body)) {
                    throw UpstreamException.OpacVerificationRequired()
                }
                if (LoginDetection.isSsoUrl(finalUrl) ||
                    LoginDetection.isCasLoginUrl(finalUrl) ||
                    finalUrl.contains("/reAuthCheck/", ignoreCase = true) ||
                    LoginDetection.isLoginHtml(body)
                ) {
                    throw UpstreamException.SessionExpired("统一认证会话已过期，无法登录图书馆读者账号")
                }
                if (it.code !in 200..299) {
                    throw UpstreamException.UpstreamFailure("图书馆读者登录返回 HTTP ${it.code}")
                }
                val host = runCatching { URI(finalUrl).host?.lowercase() }.getOrNull()
                if (host != opacHost) {
                    throw UpstreamException.UpstreamFailure("图书馆读者登录跳转到了未知地址")
                }
                readerVerified = true
                cookieStore?.flushSafely()
            }
        }
    }

    private suspend fun readJson(request: Request, label: String): JsonObject {
        val text = readText(request, label)
        if (text.startsWith("<")) {
            throw UpstreamException.OpacVerificationRequired("图书馆会话未就绪，请重新验证")
        }
        val root = runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrElse { throw UpstreamException.UpstreamFailure("${label}返回了非 JSON 响应") }
        return root
    }

    private suspend fun readText(request: Request, label: String): String {
        val response = asTransport { UpstreamHttp.execute(client, request) }
        return response.use {
            val finalUrl = it.request.url.toString()
            val text = asTransport { it.body.string() }.trim()
            if (LoginDetection.isSsoUrl(finalUrl) || LoginDetection.isLoginHtml(text)) {
                throw UpstreamException.SessionExpired("统一认证会话已过期，请续期或重新登录")
            }
            if (OpacNormalizer.isWafHtml(text)) {
                throw UpstreamException.OpacVerificationRequired()
            }
            if (it.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("${label}返回 HTTP ${it.code}")
            }
            if (text.isEmpty()) {
                throw UpstreamException.UpstreamFailure("${label}返回空响应")
            }
            text
        }
    }

    companion object {
        const val ORIGIN = "https://lib.cuc.edu.cn"
        const val HOST = "lib.cuc.edu.cn"
        const val CAS_LOGIN_URL = "$ORIGIN/caslogin.html"
        const val SEARCH_PAGE_URL = "$ORIGIN/search-full-result1.html"
    }
}

private fun kotlinx.serialization.json.JsonElement?.asTextOrNull(): String? =
    (this as? JsonPrimitive)?.contentOrNull?.trim()

private fun kotlinx.serialization.json.JsonElement?.asIntOrNull(): Int? {
    val primitive = this as? JsonPrimitive ?: return null
    return primitive.intOrNull ?: primitive.contentOrNull?.trim()?.toIntOrNull()
}