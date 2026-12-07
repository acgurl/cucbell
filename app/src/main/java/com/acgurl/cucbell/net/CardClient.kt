package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.CardAccount
import com.acgurl.cucbell.parsing.CardBills
import com.acgurl.cucbell.parsing.CardBillsSource
import com.acgurl.cucbell.parsing.CardLedger
import com.acgurl.cucbell.parsing.CardNormalizer
import com.acgurl.cucbell.parsing.CardTradeType
import com.acgurl.cucbell.parsing.CardTransactionPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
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
import java.time.YearMonth
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

/**
 * 校园卡服务大厅协议客户端（v2.0 D11，对照引擎 card.js 翻译）：
 * - 引导提取 openid / idserial / RSA 公钥 / 交易类型映射；
 * - `/index` 公钥兜底请求必须带当前 Cookie（确保负载均衡落同一节点），且使用不写回 Cookie 的客户端（防匿名会话覆盖）；
 * - 业务接口双向加解密（AES-128-ECB + RSA-PKCS1），失败按 card.js 重试 3 次。
 */
class CardClient(
    private val client: OkHttpClient,
    private val noSaveCookieClient: OkHttpClient,
    private val cookieStore: CookieStore,
    private val baseUrl: String = BASE_URL,
) {

    private data class CardContext(
        val openid: String,
        val idserial: String,
        val publicKey: String,
        val typeOptions: Map<String, String> = emptyMap(),
    )

    private class MutableContext(
        var openid: String? = null,
        var idserial: String? = null,
        var publicKey: String? = null,
        val typeOptions: MutableMap<String, String> = linkedMapOf(),
    ) {
        fun isComplete(): Boolean =
            !openid.isNullOrBlank() && !idserial.isNullOrBlank() && !publicKey.isNullOrBlank()

        fun toImmutable(): CardContext = CardContext(
            openid = openid.orEmpty(),
            idserial = idserial.orEmpty(),
            publicKey = publicKey.orEmpty(),
            typeOptions = typeOptions.toMap(),
        )
    }

    private data class PageResult(
        val url: String,
        val code: Int,
        val html: String,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val cardHost: String = runCatching { URI(baseUrl).host }.getOrNull() ?: "pcard.cuc.edu.cn"
    private val bootstrapMutex = Mutex()
    private val reloginMutex = Mutex()

    @Volatile
    private var context: CardContext? = null

    @Volatile
    private var authGeneration: Long = 0L

    fun clearSessionCache() {
        context = null
    }

    suspend fun account(): CardAccount {
        var lastError: Throwable? = null
        for (attempt in 0 until 3) {
            try {
                val ctx = bootstrap()
                val sealed = runCatching {
                    CampusCrypto.sealIdserial(ctx.idserial, ctx.publicKey)
                }.getOrElse { err ->
                    throw UpstreamException.UpstreamFailure("校园卡请求加密失败：${err.message ?: ""}".trim())
                }
                val body = buildJsonObject {
                    put("data", sealed.data)
                    put("aesKey", sealed.aesKey)
                }
                val resultData = postJson("/business/getCardUserInfoByIdserial", body)
                return CardNormalizer.normalizeAccount(resultData as? JsonObject)
            } catch (err: UpstreamException.SessionExpired) {
                throw err
            } catch (err: Throwable) {
                lastError = err
                context = null
                if (attempt < 2) {
                    if (attempt == 1) {
                        cookieStore.clearDomain(cardHost)
                    }
                    delay(if (attempt == 0) 300L else 600L)
                }
            }
        }
        throw (lastError ?: UpstreamException.UpstreamFailure("校园卡账户查询失败"))
    }

    suspend fun ledger(
        months: Int = 6,
        now: YearMonth = YearMonth.now(),
    ): CardLedger {
        require(months in 1..12) { "账单月份数应为 1-12" }
        val monthList = CardNormalizer.lastMonths(months, now)
        val from = YearMonth.parse(monthList.first()).atDay(1).toString()
        val to = YearMonth.parse(monthList.last()).atEndOfMonth().toString()
        val all = allTransactions(
            from = from,
            to = to,
            type = CardTradeType.ALL,
            pageSize = MAX_PAGE_SIZE,
        )
        val sorted = CardNormalizer.sortTransactionsNewestFirst(all.items)
        val bills = CardNormalizer.aggregateMonthlyConsumption(monthList, sorted)
        return CardLedger(
            bills = bills,
            transactions = sorted,
        )
    }

    suspend fun bills(
        months: Int = 6,
        source: CardBillsSource = CardBillsSource.AUTO,
        now: YearMonth = YearMonth.now(),
    ): CardBills {
        require(months in 1..12) { "账单月份数应为 1-12" }
        val monthList = CardNormalizer.lastMonths(months, now)
        if (source == CardBillsSource.TRANSACTIONS) {
            return monthlyTotals(monthList)
        }

        val rawBills = try {
            val ctx = bootstrap()
            val body = buildJsonObject {
                put("startdate", monthList.first())
                put("enddate", monthList.last())
                put(
                    "dateArray",
                    JsonArray(monthList.map { JsonPrimitive(it) }),
                )
                put("openid", ctx.openid)
            }
            val resultData = postJson("/bill/queryUserMonthlybillHalfOfYear", body)
            CardNormalizer.normalizeBills(resultData, monthList)
        } catch (err: CancellationException) {
            throw err
        } catch (err: UpstreamException.SessionExpired) {
            throw err
        } catch (err: Throwable) {
            if (source == CardBillsSource.BILLS) throw err
            null
        }

        if (source == CardBillsSource.BILLS) {
            return rawBills!!
        }
        if (rawBills != null && rawBills.hasNonZeroAmount()) {
            return rawBills
        }
        return monthlyTotals(monthList)
    }

    suspend fun monthlyTotals(months: List<String>): CardBills {
        require(months.isNotEmpty()) { "缺少月份列表" }
        val from = YearMonth.parse(months.first()).atDay(1).toString()
        val to = YearMonth.parse(months.last()).atEndOfMonth().toString()
        val all = allTransactions(
            from = from,
            to = to,
            type = CardTradeType.CONSUMPTION,
            pageSize = MAX_PAGE_SIZE,
        )
        return CardNormalizer.aggregateMonthlyConsumption(months, all.items)
    }

    suspend fun allTransactions(
        from: String,
        to: String,
        type: CardTradeType = CardTradeType.ALL,
        pageSize: Int = MAX_PAGE_SIZE,
        maxPages: Int = MAX_AUTO_PAGES,
    ): CardTransactionPage {
        require(maxPages >= 1) { "最大页数应大于等于 1" }
        val first = transactions(
            from = from,
            to = to,
            type = type,
            page = 1,
            pageSize = pageSize,
        )
        if (first.totalPages <= 1 || first.items.isEmpty() || maxPages == 1) {
            return first
        }
        val targetPages = minOf(first.totalPages, maxPages)
        val sem = Semaphore(TX_FETCH_CONCURRENCY)
        val restPages = coroutineScope {
            (2..targetPages).map { p ->
                async {
                    sem.withPermit {
                        transactions(
                            from = from,
                            to = to,
                            type = type,
                            page = p,
                            pageSize = pageSize,
                        )
                    }
                }
            }.awaitAll()
        }
        val combined = first.items + restPages.flatMap { it.items }
        val pageSum = combined.sumOf { (it.amount * 100.0).roundToLong() } / 100.0
        return first.copy(
            items = combined,
            pageSum = pageSum,
        )
    }

    suspend fun transactions(
        from: String,
        to: String,
        type: CardTradeType = CardTradeType.ALL,
        page: Int = 1,
        pageSize: Int = 20,
    ): CardTransactionPage {
        require(page >= 1) { "页码应大于等于 1" }
        require(pageSize in 1..MAX_PAGE_SIZE) { "每页条数应为 1-$MAX_PAGE_SIZE" }
        val ctx = bootstrap()
        val resolvedType = resolveType(type, ctx.typeOptions)
        val body = buildJsonObject {
            put("starttime", from)
            put("endtime", to)
            put("tradetype", resolvedType)
            put("datetype", "1")
            // 注意：上游 thirdQuerSelfTrade 的 pageNumber 为 0-based
            put("pageNumber", page - 1)
            put("pageSize", pageSize)
            put("idserial", ctx.idserial)
        }
        val resultData = postJson("/business/thirdQuerSelfTrade", body)
        return CardNormalizer.normalizeTransactionPage(resultData as? JsonObject, page, pageSize)
    }

    private fun resolveType(type: CardTradeType, typeOptions: Map<String, String>): String {
        val label = type.optionLabel ?: return type.defaultCode
        return typeOptions[label]?.takeIf { it.isNotBlank() } ?: type.defaultCode
    }

    private suspend fun bootstrap(): CardContext {
        context?.let { return it }
        return bootstrapMutex.withLock {
            context?.let { return@withLock it }
            val collected = MutableContext()
            var lastError: Throwable? = null

            val paths: List<(MutableContext) -> String> = listOf(
                { "/casClient/login" },
                { "/ykt/myaccount?code=5" },
                { c -> "/home/openHomePage" + openidQuery(c.openid, "?") },
                { c -> "/ykt/query?code=5" + openidQuery(c.openid, "&") },
            )

            for (buildPath in paths) {
                if (collected.isComplete()) break
                try {
                    val page = fetchPage(buildPath(collected))
                    absorb(collected, page)
                } catch (err: UpstreamException.SessionExpired) {
                    throw err
                } catch (err: Throwable) {
                    lastError = err
                }
            }

            if (collected.publicKey.isNullOrBlank()) {
                runCatching { fetchPublicPage("/index") }
                    .onSuccess { page -> collected.publicKey = extractPublicKey(page.html) }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        if (err is UpstreamException.SessionExpired) throw err
                        if (lastError == null) lastError = err
                    }
            }

            if (collected.isComplete() && collected.typeOptions.isEmpty()) {
                runCatching {
                    val openid = URLEncoder.encode(collected.openid, StandardCharsets.UTF_8.name())
                    val page = fetchPage("/ykt/query?code=5&openid=$openid")
                    collected.typeOptions.putAll(extractTypeOptions(page.html))
                }.onFailure { if (it is CancellationException) throw it }
            }

            if (!collected.isComplete()) {
                if (lastError is UpstreamException.SessionExpired) throw lastError
                if (lastError is UpstreamException.Transport) throw lastError
                throw UpstreamException.UpstreamFailure("未能从校园卡后台获取会话信息，请重试或重新登录")
            }

            collected.toImmutable().also { context = it }
        }
    }

    private suspend fun fetchPage(path: String, retried: Boolean = false): PageResult {
        val genBefore = authGeneration
        val request = Request.Builder()
            .url("$baseUrl$path")
            .get()
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        val result = response.use {
            val finalUrl = it.request.url.toString()
            val html = asTransport { it.body.string() }
            PageResult(url = finalUrl, code = it.code, html = html)
        }
        val needsLogin = result.code == 401 || result.code == 403 ||
            LoginDetection.isSsoUrl(result.url) ||
            isCardLoginHtml(result.html)
        if (!needsLogin) return result
        if (retried) {
            throw UpstreamException.SessionExpired("校园卡会话已过期，请续期或重新登录")
        }
        relogin(genBefore)
        return fetchPage(path, retried = true)
    }

    /**
     * 请求 /index 时必须带当前 Cookie（确保负载均衡命中同一后端节点），
     * 但必须使用不写入 CookieStore 的客户端，避免匿名 Set-Cookie 覆盖登录态。
     */
    private suspend fun fetchPublicPage(path: String): PageResult {
        val request = Request.Builder()
            .url("$baseUrl$path")
            .get()
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()
        val response = asTransport { UpstreamHttp.execute(noSaveCookieClient, request) }
        return response.use {
            val finalUrl = it.request.url.toString()
            val html = asTransport { it.body.string() }
            if (it.code == 401 || it.code == 403 || LoginDetection.isSsoUrl(finalUrl)) {
                throw UpstreamException.SessionExpired("校园卡会话已过期，请续期或重新登录")
            }
            PageResult(url = finalUrl, code = it.code, html = html)
        }
    }

    private suspend fun relogin(genBefore: Long) {
        reloginMutex.withLock {
            if (authGeneration != genBefore) return@withLock
            cookieStore.clearDomain(cardHost)
            context = null
            val request = Request.Builder()
                .url("$baseUrl/casClient/login")
                .get()
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            val response = asTransport { UpstreamHttp.execute(client, request) }
            response.use {
                val finalUrl = it.request.url.toString()
                val html = asTransport { it.body.string() }
                if (it.code == 401 || it.code == 403 ||
                    LoginDetection.isSsoUrl(finalUrl) ||
                    isCardLoginHtml(html)
                ) {
                    throw UpstreamException.SessionExpired("统一认证会话已过期，无法建立校园卡会话")
                }
                if (it.code !in 200..299) {
                    throw UpstreamException.UpstreamFailure("校园卡登录跳转返回 HTTP ${it.code}")
                }
            }
            authGeneration++
            cookieStore.flushSafely()
        }
    }

    private suspend fun postJson(
        path: String,
        body: JsonObject,
        retried: Boolean = false,
    ): JsonElement? {
        val genBefore = authGeneration
        val ctx = bootstrap()
        val encodedOpenid = URLEncoder.encode(ctx.openid, StandardCharsets.UTF_8.name())
        val request = Request.Builder()
            .url("$baseUrl$path?openid=$encodedOpenid")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("X-Requested-With", "XMLHttpRequest")
            .build()

        val response = asTransport { UpstreamHttp.execute(client, request) }
        val statusCode: Int
        val finalUrl: String
        val rawText: String
        response.use {
            statusCode = it.code
            finalUrl = it.request.url.toString()
            rawText = asTransport { it.body.string() }
        }

        if (statusCode == 401 || statusCode == 403 || LoginDetection.isSsoUrl(finalUrl)) {
            context = null
            if (retried) throw UpstreamException.SessionExpired("校园卡会话已过期，请续期或重新登录")
            relogin(genBefore)
            return postJson(path, body, retried = true)
        }

        val trimmed = rawText.trim()
        if (trimmed.startsWith("<")) {
            if (isCardLoginHtml(trimmed)) {
                context = null
                if (retried) throw UpstreamException.SessionExpired("校园卡会话已过期，请续期或重新登录")
                relogin(genBefore)
                return postJson(path, body, retried = true)
            }
            throw UpstreamException.UpstreamFailure("校园卡接口返回了 HTML 页面")
        }
        if (trimmed.isEmpty()) {
            throw UpstreamException.UpstreamFailure("校园卡接口返回空响应")
        }
        if (statusCode !in 200..299) {
            throw UpstreamException.UpstreamFailure("校园卡接口返回 HTTP $statusCode")
        }

        val parsed = runCatching { json.parseToJsonElement(trimmed).jsonObject }
            .getOrElse { throw UpstreamException.UpstreamFailure("校园卡接口返回了无法解析的 JSON") }
        val unwrapped = CampusCrypto.unwrapCardEnvelope(parsed)
        val successPrim = unwrapped["success"] as? JsonPrimitive
        val isSuccess = successPrim?.booleanOrNull
            ?: (successPrim?.contentOrNull?.equals("true", ignoreCase = true) == true)
        if (!isSuccess) {
            val msg = (unwrapped["message"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: "校园卡接口返回失败"
            throw UpstreamException.UpstreamFailure(msg)
        }
        return unwrapped["resultData"]
    }

    private fun absorb(collected: MutableContext, page: PageResult) {
        extractOpenid(page.url, page.html)?.let { collected.openid = it }
        extractIdserial(page.html)?.let { collected.idserial = it }
        extractPublicKey(page.html)?.let { collected.publicKey = it }
        if (TRADETYPE_MARKER_REGEX.containsMatchIn(page.html)) {
            collected.typeOptions.putAll(extractTypeOptions(page.html))
        }
    }

    private fun openidQuery(openid: String?, separator: String): String {
        if (openid.isNullOrBlank()) return ""
        return "${separator}openid=${URLEncoder.encode(openid, StandardCharsets.UTF_8.name())}"
    }

    companion object {
        const val BASE_URL = "https://pcard.cuc.edu.cn/servicehall"
        const val MAX_PAGE_SIZE = 50
        const val MAX_AUTO_PAGES = 60
        private const val TX_FETCH_CONCURRENCY = 3
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        // 解析热路径（账单最多翻 60 页）用到的正则全部预编译/按参数名缓存
        private val TRADETYPE_MARKER_REGEX =
            Regex("""id=["']tradetype["']""", RegexOption.IGNORE_CASE)
        private val TRADETYPE_SELECT_REGEX =
            Regex("""<select[^>]*id=["']tradetype["'][^>]*>([\s\S]*?)</select>""", RegexOption.IGNORE_CASE)
        private val OPTION_REGEX =
            Regex("""<option[^>]*value=["']([^"']*)["'][^>]*>([\s\S]*?)</option>""", RegexOption.IGNORE_CASE)
        private val TAG_REGEX = Regex("""<[^>]+>""")
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val TITLE_REGEX = Regex("""<title[^>]*>([\s\S]{0,160}?)</title>""", RegexOption.IGNORE_CASE)
        private val LOGIN_TITLE_REGEX = Regex("""统一身份认证|用户登录|登录""")
        private val PUBLIC_KEY_BLOCK_REGEX =
            Regex("""-----BEGIN (?:RSA )?PUBLIC KEY-----[\s\S]*?-----END (?:RSA )?PUBLIC KEY-----""")
        private val PUBLIC_KEY_ASSIGNED_REGEX =
            Regex("""rasPublicKey['"]?\s*,\s*['"]([A-Za-z0-9+/=\s]{100,})['"]""", RegexOption.IGNORE_CASE)
        private val PUBLIC_KEY_FIELD_REGEX =
            Regex("""(?:publicKey|rasPublicKey)['"]?\s*[:=]\s*['"]([A-Za-z0-9+/=\s]{100,})['"]""", RegexOption.IGNORE_CASE)
        private val PUBLIC_KEY_BODY_REGEX = Regex("""(MII[A-Za-z0-9+/=\s]{100,})""")
        private val PARAM_PATTERN_CACHE = ConcurrentHashMap<String, List<Regex>>()

        internal fun extractParam(html: String?, name: String, plural: Boolean = false): String? {
            if (html.isNullOrEmpty()) return null
            val names = name + if (plural) "s?" else ""
            val patterns = PARAM_PATTERN_CACHE.computeIfAbsent(names) {
                listOf(
                    Regex("""<input[^>]*id=["']$names["'][^>]*value=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
                    Regex("""<input[^>]*value=["']([^"']+)["'][^>]*id=["']$names["']""", RegexOption.IGNORE_CASE),
                    Regex("""<input[^>]*name=["']$names["'][^>]*value=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
                    Regex("""(?:[?&]|&amp;)$names=([^&#"'\s<>]+)""", RegexOption.IGNORE_CASE),
                    Regex("""["']$names["']\s*[:=]\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
                    Regex("""\b$names\s*[:=]\s*["']?([A-Za-z0-9._%~-]+)""", RegexOption.IGNORE_CASE),
                )
            }
            for (re in patterns) {
                val match = re.find(html) ?: continue
                val raw = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: continue
                return runCatching { URLDecoder.decode(raw, StandardCharsets.UTF_8.name()).trim() }
                    .getOrElse { raw.trim() }
            }
            return null
        }

        internal fun extractOpenid(url: String?, html: String?): String? {
            if (!url.isNullOrBlank()) {
                val query = runCatching { URI(url).rawQuery }.getOrNull().orEmpty()
                for (pair in query.split('&')) {
                    val key = pair.substringBefore('=')
                    if (key.equals("openid", ignoreCase = true)) {
                        val value = pair.substringAfter('=', "")
                        if (value.isNotBlank()) {
                            return runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()).trim() }
                                .getOrElse { value.trim() }
                        }
                    }
                }
            }
            return extractParam(html, "openid")
        }

        internal fun extractIdserial(html: String?): String? =
            extractParam(html, "idserial", plural = true)

        internal fun extractPublicKey(text: String?): String? {
            if (text.isNullOrBlank()) return null
            val normalized = text.replace("\\/", "/").replace("\\n", "\n")
            PUBLIC_KEY_BLOCK_REGEX.find(normalized)?.let { return it.value }
            PUBLIC_KEY_ASSIGNED_REGEX.find(normalized)
                ?.let { return it.groupValues[1].replace(WHITESPACE_REGEX, "") }
            PUBLIC_KEY_FIELD_REGEX.find(normalized)
                ?.let { return it.groupValues[1].replace(WHITESPACE_REGEX, "") }
            PUBLIC_KEY_BODY_REGEX.find(normalized)
                ?.let { return it.groupValues[1].replace(WHITESPACE_REGEX, "") }
            return null
        }

        internal fun extractTypeOptions(html: String?): Map<String, String> {
            if (html.isNullOrEmpty()) return emptyMap()
            val select = TRADETYPE_SELECT_REGEX.find(html) ?: return emptyMap()
            val result = linkedMapOf<String, String>()
            for (match in OPTION_REGEX.findAll(select.groupValues[1])) {
                val label = match.groupValues[2].replace(TAG_REGEX, "").trim()
                if (label.isNotEmpty()) {
                    result[label] = match.groupValues[1]
                }
            }
            return result
        }

        internal fun isCardLoginHtml(html: String?): Boolean {
            if (html.isNullOrEmpty()) return false
            if (LoginDetection.isLoginHtml(html)) return true
            val title = TITLE_REGEX.find(html)?.groupValues?.get(1)?.trim().orEmpty()
            return LOGIN_TITLE_REGEX.containsMatchIn(title)
        }
    }
}
