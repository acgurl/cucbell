package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.IdentityQrCode
import com.acgurl.cucbell.parsing.IdentityQrNormalizer
import com.acgurl.cucbell.parsing.IdentityQrPhoto
import com.acgurl.cucbell.parsing.ParsedIdentityQrPage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * 校园身份二维码（校园码）客户端（v2.0 D11，对照 cuc_api identity-qrcode.js）：
 * - 页面接口与取码接口均在 `sso.cuc.edu.cn` 下，判定鉴权失效必须检查 `/authserver/login` 路径或登录页 HTML；
 * - 首次加载拉取页面元数据与场景配置并缓存，后续 15 秒刷新走 1-RTT `POST` 取码，遇 `errcode=999` 自动重建页面上下文重试。
 */
class IdentityQrCodeClient(
    private val client: OkHttpClient,
    private val ssoOrigin: String = SSO_ORIGIN,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Volatile
    private var cachedPage: ParsedIdentityQrPage? = null

    fun clearSessionCache() {
        cachedPage = null
    }

    suspend fun fetchPage(): ParsedIdentityQrPage {
        val pageUrl = "$ssoOrigin$PAGE_PATH"
        val request = Request.Builder()
            .url(pageUrl)
            .get()
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()

        val response = asTransport { UpstreamHttp.execute(client, request) }
        var retryViaCas = false
        val firstHtml = response.use {
            val finalUrl = it.request.url.toString()
            if (LoginDetection.isCasLoginUrl(finalUrl)) {
                throw UpstreamException.SessionExpired("统一认证会话已过期，请续期或重新登录")
            }
            val body = asTransport { it.body.string() }
            if (LoginDetection.isLoginHtml(body)) {
                throw UpstreamException.SessionExpired("统一认证会话已过期，请续期或重新登录")
            }
            if (it.code == 401 || it.code == 403) {
                retryViaCas = true
                null
            } else if (it.code != 200) {
                throw UpstreamException.UpstreamFailure("校园身份二维码页面返回 HTTP ${it.code}")
            } else {
                body
            }
        }

        val html = if (!retryViaCas && firstHtml != null) {
            firstHtml
        } else {
            val encodedService = URLEncoder.encode(pageUrl, StandardCharsets.UTF_8.name())
            val casReq = Request.Builder()
                .url("$ssoOrigin/authserver/login?service=$encodedService")
                .get()
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            val casResp = asTransport { UpstreamHttp.execute(client, casReq) }
            casResp.use {
                val finalUrl = it.request.url.toString()
                if (it.code == 401 || it.code == 403 || LoginDetection.isCasLoginUrl(finalUrl)) {
                    throw UpstreamException.SessionExpired("统一认证会话已过期，请续期或重新登录")
                }
                val body = asTransport { it.body.string() }
                if (LoginDetection.isLoginHtml(body)) {
                    throw UpstreamException.SessionExpired("统一认证会话已过期，请续期或重新登录")
                }
                if (it.code != 200) {
                    throw UpstreamException.UpstreamFailure("校园身份二维码页面返回 HTTP ${it.code}")
                }
                body
            }
        }

        val parsed = IdentityQrNormalizer.parseIdentityQrPage(html)
        cachedPage = parsed
        return parsed
    }

    suspend fun fetchPhoto(
        sceneWid: String,
        photoPath: String = DEFAULT_PHOTO_PATH,
        verifiedSession: Boolean = false,
    ): IdentityQrPhoto {
        val cleanWid = sceneWid.trim()
        require(cleanWid.isNotEmpty()) { "缺少二维码场景 ID（sceneWid）" }

        val pageUrl = "$ssoOrigin$PAGE_PATH"
        val targetUrl = URI(pageUrl).resolve(photoPath.ifBlank { DEFAULT_PHOTO_PATH }).toString()
        val formText = "sceneWid=${URLEncoder.encode(cleanWid, StandardCharsets.UTF_8.name())}"
        val request = Request.Builder()
            .url(targetUrl)
            .post(formText.toRequestBody(FORM_MEDIA_TYPE))
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("Origin", ssoOrigin)
            .header("Referer", pageUrl)
            .build()

        val response = asTransport { UpstreamHttp.execute(client, request) }
        val payload = response.use {
            val finalUrl = it.request.url.toString()
            if (it.code == 401 || it.code == 403 || LoginDetection.isCasLoginUrl(finalUrl)) {
                throw UpstreamException.SessionExpired("统一认证会话已过期，请续期或重新登录")
            }
            val text = asTransport { it.body.string() }
            if (LoginDetection.isLoginHtml(text)) {
                throw UpstreamException.SessionExpired("统一认证会话已过期，请续期或重新登录")
            }
            if (it.code != 200) {
                throw UpstreamException.UpstreamFailure("校园身份二维码生成接口返回 HTTP ${it.code}")
            }
            val trimmed = text.trim()
            if (trimmed.isEmpty()) {
                throw UpstreamException.UpstreamFailure("校园身份二维码接口返回空响应")
            }
            runCatching { json.parseToJsonElement(trimmed).jsonObject }
                .getOrElse { throw UpstreamException.UpstreamFailure("校园身份二维码接口返回了非 JSON 响应") }
        }

        return parsePhotoPayload(payload, verifiedSession)
    }

    suspend fun loadQrCode(
        sceneQuery: String? = null,
        forcePageRefresh: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
    ): IdentityQrCode {
        if (!forcePageRefresh) {
            val cached = cachedPage
            if (cached != null && cached.info.enabled) {
                val fastResult = runCatching {
                    val scene = IdentityQrNormalizer.resolveScene(cached.info.scenes, sceneQuery)
                    val sceneId = scene.id
                        ?: throw UpstreamException.UpstreamFailure("校园身份二维码场景缺少 ID")
                    val photo = fetchPhoto(
                        sceneWid = sceneId,
                        photoPath = cached.photoPath,
                        verifiedSession = false,
                    )
                    IdentityQrCode(
                        info = cached.info,
                        scene = scene,
                        photo = photo,
                        generatedAtMillis = nowMillis,
                        expiresAtMillis = nowMillis + photo.validTimeSec * 1000L,
                    )
                }
                if (fastResult.isSuccess) {
                    return fastResult.getOrThrow()
                }
                val err = fastResult.exceptionOrNull()
                if (err !is UpstreamException.SessionExpired) {
                    throw err!!
                }
                cachedPage = null
            }
        }

        val page = fetchPage()
        if (!page.info.enabled) {
            throw UpstreamException.UpstreamFailure("校园身份二维码未启用或链接已失效")
        }
        val scene = IdentityQrNormalizer.resolveScene(page.info.scenes, sceneQuery)
        val sceneId = scene.id
            ?: throw UpstreamException.UpstreamFailure("校园身份二维码场景缺少 ID")
        val photo = fetchPhoto(
            sceneWid = sceneId,
            photoPath = page.photoPath,
            verifiedSession = true,
        )
        return IdentityQrCode(
            info = page.info,
            scene = scene,
            photo = photo,
            generatedAtMillis = nowMillis,
            expiresAtMillis = nowMillis + photo.validTimeSec * 1000L,
        )
    }

    private fun parsePhotoPayload(payload: JsonObject, verifiedSession: Boolean): IdentityQrPhoto {
        val errcode = (payload["errcode"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        when (errcode) {
            "0" -> {
                val rawImage = (payload["qrCodeImageBase64"] as? JsonPrimitive)?.contentOrNull
                val (mimeType, base64) = IdentityQrNormalizer.parseDataUrl(rawImage)
                    ?: throw UpstreamException.UpstreamFailure("校园身份二维码图片数据格式异常")
                val validTimeRaw = (payload["validTime"] as? JsonPrimitive)?.let { prim ->
                    prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull()
                }
                val validTimeSec = validTimeRaw?.takeIf { it > 0 } ?: DEFAULT_VALID_TIME_SEC
                return IdentityQrPhoto(
                    mimeType = mimeType,
                    base64 = base64,
                    validTimeSec = validTimeSec,
                )
            }
            "666" -> throw UpstreamException.UpstreamFailure("校园身份二维码生成失败（场景无效或暂不可用）")
            else -> {
                if (!verifiedSession) {
                    throw UpstreamException.SessionExpired("统一认证会话已过期，请续期或重新登录")
                }
                val codeLabel = errcode.ifEmpty { "unknown" }
                throw UpstreamException.UpstreamFailure("校园身份二维码接口返回错误码 $codeLabel")
            }
        }
    }

    companion object {
        const val SSO_ORIGIN = "https://sso.cuc.edu.cn"
        const val PAGE_PATH = "/authserver/identityQrCode/getExIdentityQrCode.do"
        const val DEFAULT_PHOTO_PATH = IdentityQrNormalizer.DEFAULT_PHOTO_PATH
        const val DEFAULT_VALID_TIME_SEC = 15
        private val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
    }
}
