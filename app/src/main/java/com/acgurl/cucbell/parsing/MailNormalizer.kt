package com.acgurl.cucbell.parsing

import com.acgurl.cucbell.net.RawMailAttachment
import com.acgurl.cucbell.net.RawMailDetail
import com.acgurl.cucbell.net.RawMailFolder
import com.acgurl.cucbell.net.RawMailMessage
import com.acgurl.cucbell.util.Dates
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * 校内邮箱（网易企业邮 Coremail JS6）归一化（只读）。
 *
 * 上游字段一律可空：文件夹统计、地址、日期、布尔标记与附件都可能缺失或类型漂移；
 * 列表按「单条失败跳过」处理，任何一条异常都不阻塞其余邮件。
 */

data class MailFolder(
    val id: String,
    val name: String? = null,
    val system: Boolean? = null,
    val unreadCount: Int? = null,
    val messageCount: Int? = null,
)

data class MailSummary(
    val id: String,
    val subject: String? = null,
    val from: String? = null,
    val sentAtEpochMillis: Long? = null,
    val receivedAtEpochMillis: Long? = null,
    val read: Boolean? = null,
    val hasAttachment: Boolean? = null,
    val flagged: Boolean? = null,
    val sizeBytes: Long? = null,
    val priority: Int? = null,
)

data class MailAttachment(
    val id: String? = null,
    val fileName: String? = null,
    val contentType: String? = null,
    val sizeBytes: Long? = null,
    val inlined: Boolean = false,
)

data class MailDetail(
    val id: String,
    val subject: String? = null,
    val from: String? = null,
    val to: String? = null,
    val cc: String? = null,
    val sentAtEpochMillis: Long? = null,
    val receivedAtEpochMillis: Long? = null,
    val priority: Int? = null,
    val bodyText: String? = null,
    val attachments: List<MailAttachment> = emptyList(),
)

data class MailListPage(
    val items: List<MailSummary> = emptyList(),
    val total: Int = 0,
)

/** Coremail 系统文件夹 id 与中文兜底名（上游 name 缺失时使用）。 */
object MailSystemFolder {
    const val INBOX = "1"
    const val DRAFT = "2"
    const val SENT = "3"
    const val DELETED = "4"
    const val JUNK = "5"

    fun fallbackName(id: String?): String? = when (id) {
        INBOX -> "收件箱"
        DRAFT -> "草稿箱"
        SENT -> "已发送"
        DELETED -> "已删除"
        JUNK -> "垃圾邮件"
        else -> null
    }
}

private val mailJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

private val MAIL_ARRAY_KEYS = listOf("folders", "foldersList", "list", "messages", "rows", "data", "items")

fun normalizeMailFolders(payload: JsonElement?): List<MailFolder> =
    mailItems(payload).mapNotNull { element ->
        runCatching {
            normalizeFolder(mailJson.decodeFromJsonElement<RawMailFolder>(element))
        }.getOrNull()
    }.distinctBy { it.id }

fun normalizeMailList(payload: JsonElement?): List<MailSummary> =
    mailItems(payload).mapNotNull { element ->
        runCatching {
            normalizeSummary(mailJson.decodeFromJsonElement<RawMailMessage>(element))
        }.getOrNull()
    }

fun normalizeMailDetail(payload: JsonElement?, fallbackId: String): MailDetail? {
    val objectElement = payload as? JsonObject
        ?: mailItems(payload).firstOrNull() as? JsonObject
        ?: return null
    val raw = runCatching { mailJson.decodeFromJsonElement<RawMailDetail>(objectElement) }.getOrNull()
        ?: return null
    val id = raw.id?.textOrNull() ?: fallbackId.takeIf { it.isNotBlank() } ?: return null
    val textBody = mailBodyContent(raw.text)?.takeIf { it.isNotBlank() }
    val htmlBody = mailBodyContent(raw.html)?.takeIf { it.isNotBlank() }
    val bodyText = textBody ?: htmlBody?.let { htmlToPlainText(it) }?.takeIf { it.isNotBlank() }
    return MailDetail(
        id = id,
        subject = raw.subject?.textOrNull(),
        from = formatMailAddress(raw.from),
        to = formatMailAddress(raw.to),
        cc = formatMailAddress(raw.cc)?.takeIf { it.isNotBlank() },
        sentAtEpochMillis = parseMailEpoch(raw.sentDate),
        receivedAtEpochMillis = parseMailEpoch(raw.receivedDate),
        priority = raw.priority?.intOrNull(),
        bodyText = bodyText,
        attachments = normalizeAttachments(raw.attachments),
    )
}

private fun normalizeFolder(raw: RawMailFolder): MailFolder? {
    val id = raw.id?.textOrNull() ?: return null
    val name = raw.name?.trim()?.takeIf { it.isNotEmpty() } ?: MailSystemFolder.fallbackName(id)
    return MailFolder(
        id = id,
        name = name,
        system = raw.flags?.system?.booleanOrNull(),
        unreadCount = raw.stats?.unreadMessageCount?.intOrNull()?.coerceAtLeast(0),
        messageCount = raw.stats?.messageCount?.intOrNull()?.coerceAtLeast(0),
    )
}

private fun normalizeSummary(raw: RawMailMessage): MailSummary? {
    val id = raw.id?.textOrNull() ?: return null
    return MailSummary(
        id = id,
        subject = raw.subject?.textOrNull(),
        from = formatMailAddress(raw.from),
        sentAtEpochMillis = parseMailEpoch(raw.sentDate),
        receivedAtEpochMillis = parseMailEpoch(raw.receivedDate),
        read = raw.flags?.read?.booleanOrNull(),
        hasAttachment = raw.flags?.attached?.booleanOrNull()
            ?: raw.flags?.inlineAttached?.booleanOrNull(),
        flagged = raw.flags?.flagged?.booleanOrNull(),
        sizeBytes = raw.size?.longOrNull()?.takeIf { it > 0L },
        priority = raw.priority?.intOrNull(),
    )
}

private fun normalizeAttachments(element: JsonElement?): List<MailAttachment> =
    elementItems(element).mapNotNull { item ->
        runCatching {
            val raw = mailJson.decodeFromJsonElement<RawMailAttachment>(item)
            val id = raw.id?.textOrNull()
            val name = raw.filename?.trim()?.takeIf { it.isNotEmpty() }
                ?: raw.name?.trim()?.takeIf { it.isNotEmpty() }
            if (id == null && name == null) return@runCatching null
            MailAttachment(
                id = id,
                fileName = name,
                contentType = raw.contentType?.trim()?.takeIf { it.isNotEmpty() },
                sizeBytes = raw.estimateSize?.longOrNull()?.takeIf { it > 0L }
                    ?: raw.contentLength?.longOrNull()?.takeIf { it > 0L },
                inlined = raw.inlined?.booleanOrNull() ?: false,
            )
        }.getOrNull()
    }

/** 提取信封 `var` 里的数组；兼容直接数组或 `{ list: [...] }` 等常见包裹。 */
internal fun mailItems(payload: JsonElement?): List<JsonElement> {
    val element = payload ?: return emptyList()
    return when (element) {
        is JsonArray -> element.toList()
        is JsonObject -> MAIL_ARRAY_KEYS.firstNotNullOfOrNull { key ->
            (element[key] as? JsonArray)?.toList()?.takeIf { it.isNotEmpty() }
        }.orEmpty()
        else -> emptyList()
    }
}

private fun elementItems(element: JsonElement?): List<JsonElement> = when (element) {
    is JsonArray -> element.toList()
    is JsonObject -> listOf(element)
    else -> emptyList()
}

private fun mailBodyContent(element: JsonElement?): String? = when (element) {
    is JsonPrimitive -> element.contentOrNull
    is JsonObject -> (element["content"] ?: element["text"] ?: element["body"])?.let { mailBodyContent(it) }
    is JsonArray -> element.mapNotNull { mailBodyContent(it) }.joinToString("\n").takeIf { it.isNotEmpty() }
    else -> null
}

/**
 * 地址归一化：兼容纯文本、`{ name, address }` 对象与数组；
 * 数组最多展示前 20 个，避免抄送列表无限膨胀。
 */
fun formatMailAddress(element: JsonElement?, limit: Int = 20): String? = when (element) {
    null, is JsonNull -> null
    is JsonPrimitive -> element.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    is JsonObject -> {
        val name = (element["name"] ?: element["personal"])?.let { mailBodyContent(it) }?.trim()
            ?.takeIf { it.isNotEmpty() }
        val address = (
            element["address"] ?: element["mail"] ?: element["email"] ?: element["addr"]
            )?.let { mailBodyContent(it) }?.trim()?.takeIf { it.isNotEmpty() }
        when {
            name != null && address != null -> "$name <$address>"
            name != null -> name
            address != null -> address
            else -> null
        }
    }
    is JsonArray -> element.take(limit)
        .mapNotNull { formatMailAddress(it, limit) }
        .distinct()
        .joinToString(", ")
        .takeIf { it.isNotEmpty() }
}

/**
 * 邮件时间：优先按 epoch（秒或毫秒）解析；否则按 ISO-8601 解析。
 * 无时区的本地时间显式按 Asia/Shanghai 兜底（与 `Dates.parseUtcInstant` 一致）。
 */
fun parseMailEpoch(element: JsonElement?): Long? {
    val raw = mailBodyContent(element)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val numeric = raw.toLongOrNull()
    if (numeric != null) {
        if (numeric <= 0L) return null
        return if (numeric >= 100_000_000_000L) numeric else numeric * 1000L
    }
    return Dates.parseUtcInstant(raw)?.toEpochMilli()?.takeIf { it > 0L }
}

private fun JsonElement?.textOrNull(): String? = when (this) {
    null, is JsonNull -> null
    is JsonPrimitive -> contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    else -> null
}

internal fun JsonPrimitive?.intOrNull(): Int? = this?.contentOrNull?.trim()?.toIntOrNull()

internal fun JsonPrimitive?.longOrNull(): Long? = this?.contentOrNull?.trim()?.toLongOrNull()

internal fun JsonPrimitive?.booleanOrNull(): Boolean? = when (
    this?.contentOrNull?.trim()?.lowercase()
) {
    "true", "1", "yes" -> true
    "false", "0", "no" -> false
    else -> null
}

/** 短信验证码页只展示打码手机号，避免把完整号码带进 UI 或日志。 */
fun maskMailMobile(value: String?): String? {
    val digits = value?.filter { it.isDigit() }.orEmpty()
    if (digits.length < 8) return null
    return digits.take(3) + "****" + digits.takeLast(4)
}