package com.acgurl.cucbell.parsing

import com.acgurl.cucbell.net.UpstreamException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

@Serializable
data class IdentityQrUser(
    val name: String? = null,
    val studentId: String? = null,
    val category: String? = null,
    val org: String? = null,
    val sex: String? = null,
)

@Serializable
data class IdentityQrScene(
    val id: String? = null,
    val name: String? = null,
    val type: String? = null,
    val description: String? = null,
    val descriptions: List<String> = emptyList(),
    val status: Int? = null,
)

@Serializable
data class IdentityQrInfo(
    val enabled: Boolean = false,
    val user: IdentityQrUser = IdentityQrUser(),
    val scenes: List<IdentityQrScene> = emptyList(),
    val helpDesc: String? = null,
    val configDesc: String? = null,
    val usageLogEnabled: Boolean = false,
)

data class ParsedIdentityQrPage(
    val info: IdentityQrInfo,
    val photoPath: String,
)

data class IdentityQrPhoto(
    val mimeType: String,
    val base64: String,
    val validTimeSec: Int,
)

data class IdentityQrCode(
    val info: IdentityQrInfo,
    val scene: IdentityQrScene,
    val photo: IdentityQrPhoto,
    val generatedAtMillis: Long,
    val expiresAtMillis: Long,
)

/**
 * 校园身份二维码（校园码）页面与接口归一化纯函数（对照 cuc_api identity-qrcode.js & normalize/identity-qrcode.js）。
 * 自用场景不脱敏（见 docs/design.md §5.5），同时过滤上游 `operator` 等无关运维字段。
 */
object IdentityQrNormalizer {

    const val DEFAULT_PHOTO_PATH = "/authserver/identityQrCode/getExIdentityQrCodePhoto.htl"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val UNESCAPE_REGEX = Regex("""\\(["'\\])""")
    private val DATA_URL_REGEX = Regex(
        """^data:(image/[a-zA-Z0-9.+-]+);base64,([A-Za-z0-9+/=\s]+)$""",
        RegexOption.IGNORE_CASE,
    )
    private val WHITESPACE_REGEX = Regex("""\s+""")

    fun extractVueString(html: String?, key: String): String? {
        if (html.isNullOrEmpty() || key.isEmpty()) return null
        val escaped = Regex.escape(key)
        val pattern = Regex(
            """^[ \t]*$escaped\s*:\s*(['"])((?:\\.|(?!\1)[^\\\r\n])*)\1""",
            RegexOption.MULTILINE,
        )
        val match = pattern.find(html) ?: return null
        return UNESCAPE_REGEX.replace(match.groupValues[2]) { it.groupValues[1] }
    }

    fun parseTabList(raw: String?): List<IdentityQrScene> {
        if (raw.isNullOrBlank()) return emptyList()
        val decoded = decodeHtmlEntities(raw).trim()
        if (decoded.isEmpty()) return emptyList()
        val element = runCatching { json.parseToJsonElement(decoded) }
            .getOrElse {
                throw UpstreamException.UpstreamFailure("无法解析校园身份二维码场景配置（JSON 格式无效）")
            }
        val array = element as? JsonArray
            ?: throw UpstreamException.UpstreamFailure("校园身份二维码场景配置格式异常")
        return array.map { item ->
            val obj = item as? JsonObject ?: JsonObject(emptyMap())
            normalizeScene(obj)
        }
    }

    fun normalizeScene(obj: JsonObject): IdentityQrScene {
        val description = textOrNull(obj["sceneDesc"]?.asStringOrNull())
        val rawList = obj["sceneDescList"] as? JsonArray
        var descriptions = rawList?.mapNotNull { textOrNull(it.asStringOrNull()) }.orEmpty()
        if (descriptions.isEmpty() && description != null) {
            descriptions = listOf(description)
        }
        val status = (obj["status"] as? JsonPrimitive)?.let { prim ->
            prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull()
        }
        return IdentityQrScene(
            id = textOrNull(obj["wid"]?.asStringOrNull()),
            name = textOrNull(obj["sceneName"]?.asStringOrNull()),
            type = textOrNull(obj["qrcodeType"]?.asStringOrNull()),
            description = description,
            descriptions = descriptions,
            status = status,
        )
    }

    fun parseIdentityQrPage(html: String?): ParsedIdentityQrPage {
        val enable = extractVueString(html, "enable")
        val userName = extractVueString(html, "userName")
        val userId = extractVueString(html, "userId")
        val userOrg = extractVueString(html, "userOrg")
        val categoryName = extractVueString(html, "categoryName")
        val sex = extractVueString(html, "sex")
        val helpDesc = extractVueString(html, "helpDesc")
        val configDesc = extractVueString(html, "configDesc")
        val contextPathHtl = extractVueString(html, "contextPathHtl")
        val usageLogEnable = extractVueString(html, "usageLogEnable")
        val tabListRaw = extractVueString(html, "tabList")

        if (enable == null && tabListRaw == null && userId == null) {
            throw UpstreamException.UpstreamFailure("无法解析校园身份二维码页面，上游页面可能已改版")
        }

        val info = IdentityQrInfo(
            enabled = enable?.trim() == "1",
            user = IdentityQrUser(
                name = textOrNull(userName),
                studentId = textOrNull(userId),
                category = textOrNull(categoryName),
                org = textOrNull(userOrg),
                sex = normalizeSex(sex),
            ),
            scenes = parseTabList(tabListRaw),
            helpDesc = textOrNull(helpDesc),
            configDesc = textOrNull(configDesc),
            usageLogEnabled = usageLogEnable?.trim() == "1",
        )
        val photoPath = contextPathHtl?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_PHOTO_PATH
        return ParsedIdentityQrPage(info = info, photoPath = photoPath)
    }

    fun parseDataUrl(value: String?): Pair<String, String>? {
        val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = DATA_URL_REGEX.find(trimmed) ?: return null
        val cleanBase64 = WHITESPACE_REGEX.replace(match.groupValues[2], "")
        if (cleanBase64.isEmpty() || cleanBase64.equals("null", ignoreCase = true)) {
            return null
        }
        return match.groupValues[1].lowercase() to cleanBase64
    }

    fun resolveScene(scenes: List<IdentityQrScene>, query: String? = null): IdentityQrScene {
        if (scenes.isEmpty()) {
            throw UpstreamException.UpstreamFailure("未找到可用的校园身份二维码场景")
        }
        val text = query?.trim().orEmpty()
        if (text.isEmpty()) {
            return scenes.firstOrNull { it.status == 1 } ?: scenes.first()
        }

        val lower = text.lowercase()
        scenes.firstOrNull { it.id == text }?.let { return it }

        scenes.firstOrNull { scene ->
            scene.name?.lowercase() == lower || scene.type?.lowercase() == lower
        }?.let { return it }

        scenes.firstOrNull { scene ->
            scene.name?.lowercase()?.contains(lower) == true ||
                scene.description?.lowercase()?.contains(lower) == true ||
                scene.descriptions.any { it.lowercase().contains(lower) }
        }?.let { return it }

        val available = scenes.joinToString("、") { scene ->
            "${scene.name ?: scene.type ?: "未命名"}(${scene.id ?: "-"})"
        }
        throw UpstreamException.UpstreamFailure("未找到匹配的二维码场景：$text。可选场景：$available")
    }

    private fun normalizeSex(value: String?): String? = when (value?.trim()) {
        "0" -> "male"
        "1" -> "female"
        else -> null
    }

    private fun textOrNull(raw: String?): String? =
        raw?.trim()?.takeIf { it.isNotEmpty() }

    private fun kotlinx.serialization.json.JsonElement.asStringOrNull(): String? =
        (this as? JsonPrimitive)?.contentOrNull
}
