package com.acgurl.cucbell.parsing

import com.acgurl.cucbell.net.RawLmsActivity
import com.acgurl.cucbell.net.RawLmsBulletin
import com.acgurl.cucbell.net.RawLmsCourse
import com.acgurl.cucbell.net.RawLmsExam
import com.acgurl.cucbell.net.RawLmsModule
import com.acgurl.cucbell.net.RawLmsScore
import com.acgurl.cucbell.net.RawLmsScoreGroup
import com.acgurl.cucbell.net.RawLmsScoreItem
import com.acgurl.cucbell.net.RawLmsSemesterRef
import com.acgurl.cucbell.net.RawLmsTodo
import com.acgurl.cucbell.net.RawLmsVideoScore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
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

/* ───────────────────────────── 畅课课程（只读） ───────────────────────────── */

@Serializable
data class LmsSemester(
    val id: Long? = null,
    val code: String? = null,
    val name: String? = null,
    val active: Boolean = false,
)

/** 我的课程列表项。刻意不保留授课教师姓名等个人字段。 */
@Serializable
data class LmsCourse(
    val id: Long,
    val name: String,
    val code: String? = null,
    val credit: Double? = null,
    val compulsory: Boolean = false,
    val department: String? = null,
    val semesterId: Long? = null,
    val semesterName: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val url: String? = null,
)

@Serializable
data class LmsScoreItem(
    val id: Long? = null,
    val name: String,
    val type: String? = null,
    val percentage: Double? = null,
    val scored: Boolean = false,
    val inProgress: Boolean = false,
    val weight: Double? = null,
)

@Serializable
data class LmsScoreGroup(
    val id: Long? = null,
    val name: String,
    val percentage: Double? = null,
    val items: List<LmsScoreItem> = emptyList(),
)

@Serializable
data class LmsCourseScore(
    val totalScore: Double? = null,
    val bonus: Double? = null,
    val published: Boolean = false,
)

@Serializable
data class LmsVideoScore(
    val completeRate: Double? = null,
    val score: Double? = null,
)

@Serializable
data class LmsBulletin(
    val id: Long? = null,
    val title: String,
    val createdAt: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val content: String = "",
    val uploadCount: Int = 0,
)

@Serializable
data class LmsSyllabus(
    val id: Long? = null,
    val summary: String,
    val teachingType: String? = null,
    val teachingWeek: String? = null,
)

@Serializable
data class LmsModule(
    val id: Long? = null,
    val name: String,
    val sort: Int = 0,
    val hidden: Boolean = false,
    val syllabuses: List<LmsSyllabus> = emptyList(),
)

/** 单门课程的聚合详情；任一子项失败时对应字段为 null 并在 [sectionErrors] 说明。 */
@Serializable
data class LmsCourseDetail(
    val courseId: Long,
    val score: LmsCourseScore? = null,
    val scoreItems: List<LmsScoreItem> = emptyList(),
    val scoreGroups: List<LmsScoreGroup> = emptyList(),
    val videoScore: LmsVideoScore? = null,
    val bulletins: List<LmsBulletin> = emptyList(),
    val modules: List<LmsModule> = emptyList(),
    val sectionErrors: List<String> = emptyList(),
)

private fun JsonPrimitive?.toIntOrNullSafe(): Int? =
    this?.contentOrNull?.trim()?.toIntOrNull()

private fun JsonObject?.textField(key: String): String? =
    (this?.get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

fun normalizeLmsSemester(raw: RawLmsSemesterRef?): LmsSemester {
    val name = raw?.name?.trim()?.takeIf { it.isNotEmpty() }
        ?: raw?.realName?.trim()?.takeIf { it.isNotEmpty() }
    return LmsSemester(
        id = raw?.id,
        code = raw?.code?.trim()?.takeIf { it.isNotEmpty() },
        name = name,
        active = raw?.isActive == true,
    )
}

fun normalizeLmsCourse(raw: RawLmsCourse?): LmsCourse? {
    val id = raw?.id ?: return null
    val name = raw.name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val semester = normalizeLmsSemester(raw.semester)
    return LmsCourse(
        id = id,
        name = name,
        code = raw.courseCode?.trim()?.takeIf { it.isNotEmpty() },
        credit = raw.credit.toDoubleOrNullSafe(),
        compulsory = raw.compulsory == true,
        department = raw.department.textField("name"),
        semesterId = semester.id,
        semesterName = semester.name,
        startDate = raw.startDate?.trim()?.takeIf { it.isNotEmpty() },
        endDate = raw.endDate?.trim()?.takeIf { it.isNotEmpty() },
        url = raw.url?.trim()?.takeIf { it.isNotEmpty() },
    )
}

fun normalizeLmsCourses(raw: List<RawLmsCourse>?): List<LmsCourse> =
    raw.orEmpty().mapNotNull { normalizeLmsCourse(it) }

fun normalizeLmsScore(raw: RawLmsScore?): LmsCourseScore? {
    if (raw == null) return null
    return LmsCourseScore(
        totalScore = raw.totalScore.toDoubleOrNullSafe(),
        bonus = raw.bonus.toDoubleOrNullSafe(),
        published = raw.published == true,
    )
}

fun normalizeLmsScoreItem(raw: RawLmsScoreItem?): LmsScoreItem? {
    if (raw == null) return null
    val name = raw.name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return LmsScoreItem(
        id = raw.id,
        name = name,
        type = raw.type?.trim()?.takeIf { it.isNotEmpty() },
        percentage = raw.percentage.toDoubleOrNullSafe(),
        scored = raw.scored == true,
        inProgress = raw.isInProgress == true,
        weight = raw.weight.toDoubleOrNullSafe(),
    )
}

fun normalizeLmsScoreItems(raw: List<RawLmsScoreItem>?): List<LmsScoreItem> =
    raw.orEmpty().mapNotNull { normalizeLmsScoreItem(it) }

fun normalizeLmsScoreGroups(raw: List<RawLmsScoreGroup>?): List<LmsScoreGroup> =
    raw.orEmpty().mapNotNull { group ->
        val name = group.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        LmsScoreGroup(
            id = group.id,
            name = name,
            percentage = group.percentage.toDoubleOrNullSafe(),
            items = normalizeLmsScoreItems(group.items),
        )
    }

fun normalizeLmsVideoScore(raw: RawLmsVideoScore?): LmsVideoScore? {
    if (raw == null) return null
    return LmsVideoScore(
        completeRate = raw.completeRate.toDoubleOrNullSafe(),
        score = raw.score.toDoubleOrNullSafe(),
    )
}

fun normalizeLmsBulletin(raw: RawLmsBulletin?): LmsBulletin? {
    if (raw == null) return null
    val title = raw.title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return LmsBulletin(
        id = raw.id,
        title = title,
        createdAt = raw.createdAt?.trim()?.takeIf { it.isNotEmpty() },
        startTime = raw.startTime?.trim()?.takeIf { it.isNotEmpty() },
        endTime = raw.endTime?.trim()?.takeIf { it.isNotEmpty() },
        content = htmlToPlainText(raw.content),
        uploadCount = raw.uploads.orEmpty().size,
    )
}

fun normalizeLmsBulletins(raw: List<RawLmsBulletin>?): List<LmsBulletin> =
    raw.orEmpty().mapNotNull { normalizeLmsBulletin(it) }

fun normalizeLmsModules(raw: List<RawLmsModule>?): List<LmsModule> =
    raw.orEmpty().mapNotNull { module ->
        val name = module.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        LmsModule(
            id = module.id,
            name = name,
            sort = module.sort.toIntOrNullSafe() ?: 0,
            hidden = module.isHidden == true,
            syllabuses = module.syllabuses.orEmpty().mapNotNull { syllabus ->
                val summary = syllabus.summary?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null
                LmsSyllabus(
                    id = syllabus.id,
                    summary = summary,
                    teachingType = syllabus.teachingType?.trim()?.takeIf { it.isNotEmpty() },
                    teachingWeek = syllabus.teachingWeek
                        ?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() },
                )
            },
        )
    }.sortedBy { it.sort }

/**
 * 视频完成度展示：上游未说明 `complete_rate` 是 0–1 还是 0–100，
 * 这里按「≤1 视为比例、否则视为百分数」做启发式换算，仅用于展示。
 */
fun formatCompletionRate(value: Double?): String? {
    if (value == null || value < 0.0) return null
    val percent = if (value <= 1.0) value * 100.0 else value
    return "%.0f%%".format(percent.coerceAtMost(100.0))
}

/** 成绩数值展示：保留最多两位小数，整数不带小数点。 */
fun formatScoreValue(value: Double?): String? {
    if (value == null) return null
    return if (value % 1.0 == 0.0) value.toLong().toString() else "%.2f".format(value).trimEnd('0').trimEnd('.')
}
