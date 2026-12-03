package com.acgurl.cucbell.parsing

import com.acgurl.cucbell.net.RawLmsActivity
import com.acgurl.cucbell.net.RawLmsExam
import com.acgurl.cucbell.net.RawLmsTodo
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 畅课待办归一化（v2.0 D11，对照引擎 normalize/lms.js normalizeLmsTodo 翻译）。
 * 注意：endTime 为 ISO-8601 UTC（如 "2026-12-06T14:00:00Z"），
 * 消费端必须按 UTC → 本地时区解析（设计 §5.2），此处保留原始字符串。
 */

@Serializable
data class TodoItem(
    val id: Long? = null,
    val courseId: Long? = null,
    val courseName: String? = null,
    val courseCode: String? = null,
    val title: String? = null,
    val type: String? = null,
    val endTime: String? = null,
    val isLocked: Boolean = false,
)

fun normalizeTodo(raw: RawLmsTodo?): TodoItem = TodoItem(
    id = raw?.id,
    courseId = raw?.courseId,
    courseName = raw?.courseName ?: "",
    courseCode = raw?.courseCode?.takeIf { it.isNotEmpty() },
    title = raw?.title ?: "",
    type = raw?.type ?: "",
    endTime = raw?.endTime?.takeIf { it.isNotEmpty() },
    isLocked = raw?.isLocked ?: false,
)

/** 引擎 lms.todos() 的排序：endTime 升序，无 endTime 者排最后。 */
fun normalizeTodos(rawList: List<RawLmsTodo>?): List<TodoItem> =
    (rawList ?: emptyList()).map { normalizeTodo(it) }
        .sortedWith(compareBy(nullsLast()) { it.endTime })

data class TodoUpload(
    val id: Long,
    val name: String,
    val size: Long? = null,
    val type: String? = null,
    val allowDownload: Boolean = true,
)

data class TodoDetail(
    val id: Long,
    val title: String? = null,
    val type: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val isClosed: Boolean? = null,
    val scorePercentage: Double? = null,
    val completionCriterion: String? = null,
    val submitByGroup: Boolean? = null,
    val userSubmitCount: Int? = null,
    val submitTimes: Int? = null,
    val description: String = "",
    val uploads: List<TodoUpload> = emptyList(),
)

private val SCRIPT_REGEX = Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE)
private val STYLE_REGEX = Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE)
private val BR_REGEX = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
private val LI_OPEN_REGEX = Regex("""<li[^>]*>""", RegexOption.IGNORE_CASE)
private val LI_CLOSE_REGEX = Regex("""</li>""", RegexOption.IGNORE_CASE)
private val BLOCK_CLOSE_REGEX = Regex("""</(?:p|div|h[1-6]|tr|section|article|blockquote)>""", RegexOption.IGNORE_CASE)
private val TAG_REGEX = Regex("""<[^>]+>""")
private val HEX_ENTITY_REGEX = Regex("""&#x([0-9a-fA-F]+);""")
private val DEC_ENTITY_REGEX = Regex("""&#(\d+);""")
private val HORIZONTAL_WS_REGEX = Regex("""[ \t\u00A0]+""")

/** 将畅课活动 HTML 描述转为保留段落换行的纯文本（对照引擎 normalize/lms.js plainText）。 */
fun htmlToPlainText(html: String?): String {
    if (html.isNullOrBlank()) return ""
    val withoutScripts = html
        .replace(SCRIPT_REGEX, " ")
        .replace(STYLE_REGEX, " ")
    val withBreaks = withoutScripts
        .replace(BR_REGEX, "\n")
        .replace(LI_OPEN_REGEX, "• ")
        .replace(LI_CLOSE_REGEX, "\n")
        .replace(BLOCK_CLOSE_REGEX, "\n")
    val stripped = withBreaks.replace(TAG_REGEX, " ")
    val decoded = decodeHtmlEntities(stripped)
    val rawLines = decoded.split('\n').map { line ->
        line.replace(HORIZONTAL_WS_REGEX, " ").trim()
    }
    val collapsed = mutableListOf<String>()
    for (line in rawLines) {
        if (line.isNotEmpty() || (collapsed.isNotEmpty() && collapsed.last().isNotEmpty())) {
            collapsed.add(line)
        }
    }
    return collapsed.joinToString("\n").trim()
}

internal fun decodeHtmlEntities(text: String): String {
    val named = text
        .replace("&nbsp;", " ", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)
        .replace("&lt;", "<", ignoreCase = true)
        .replace("&gt;", ">", ignoreCase = true)
        .replace("&quot;", "\"", ignoreCase = true)
        .replace("&#39;", "'")
        .replace("&apos;", "'", ignoreCase = true)
        .replace("&mdash;", "—", ignoreCase = true)
        .replace("&ndash;", "–", ignoreCase = true)
    val hexDecoded = HEX_ENTITY_REGEX.replace(named) { match ->
        val code = match.groupValues[1].toIntOrNull(16)
        if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else match.value
    }
    return DEC_ENTITY_REGEX.replace(hexDecoded) { match ->
        val code = match.groupValues[1].toIntOrNull()
        if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else match.value
    }
}

private fun JsonPrimitive?.toDoubleOrNullSafe(): Double? =
    this?.contentOrNull?.trim()?.toDoubleOrNull()

fun normalizeActivityDetail(raw: RawLmsActivity, fallbackId: Long): TodoDetail {
    val uploads = raw.uploads.orEmpty().mapNotNull { u ->
        val uploadId = u.id ?: return@mapNotNull null
        val name = u.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        TodoUpload(
            id = uploadId,
            name = name,
            size = u.size,
            type = u.type?.trim()?.takeIf { it.isNotEmpty() },
            allowDownload = u.allowDownload ?: true,
        )
    }
    return TodoDetail(
        id = raw.id ?: fallbackId,
        title = raw.title?.trim()?.takeIf { it.isNotEmpty() },
        type = raw.type?.trim()?.takeIf { it.isNotEmpty() },
        startTime = raw.startTime?.trim()?.takeIf { it.isNotEmpty() },
        endTime = raw.deadline?.trim()?.takeIf { it.isNotEmpty() }
            ?: raw.endTime?.trim()?.takeIf { it.isNotEmpty() },
        isClosed = raw.isClosed,
        scorePercentage = (raw.scorePercentage ?: raw.data?.scorePercentage).toDoubleOrNullSafe(),
        completionCriterion = raw.completionCriterion?.trim()?.takeIf { it.isNotEmpty() },
        submitByGroup = raw.submitByGroup,
        userSubmitCount = raw.userSubmitCount,
        submitTimes = raw.submitTimes ?: raw.data?.submitTimes,
        description = htmlToPlainText(raw.data?.description),
        uploads = uploads,
    )
}

fun normalizeExamDetail(raw: RawLmsExam, fallbackId: Long): TodoDetail = TodoDetail(
    id = raw.id ?: fallbackId,
    title = raw.title?.trim()?.takeIf { it.isNotEmpty() },
    type = raw.type?.trim()?.takeIf { it.isNotEmpty() } ?: "exam",
    startTime = raw.startTime?.trim()?.takeIf { it.isNotEmpty() },
    endTime = raw.endTime?.trim()?.takeIf { it.isNotEmpty() },
    isClosed = raw.isClosed,
    scorePercentage = raw.scorePercentage.toDoubleOrNullSafe(),
    description = htmlToPlainText(raw.description),
)

fun todoTypeLabel(type: String?): String = when (type?.trim()?.lowercase()) {
    "homework" -> "作业"
    "exam" -> "考试"
    "online_video" -> "视频"
    "material" -> "资料"
    "forum" -> "讨论"
    "rollcall" -> "签到"
    "questionnaire" -> "问卷"
    "live" -> "直播"
    null, "" -> "待办"
    else -> type.trim()
}

fun formatFileSize(bytes: Long?): String? {
    if (bytes == null || bytes < 0L) return null
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}

fun formatScorePercentage(value: Double?): String? {
    if (value == null || value <= 0.0) return null
    val formatted = if (value % 1.0 == 0.0) {
        value.toLong().toString()
    } else {
        "%.2f".format(value).trimEnd('0').trimEnd('.')
    }
    return "$formatted%"
}
