package com.acgurl.cucbell.parsing

import com.acgurl.cucbell.net.RawAdjustRow
import com.acgurl.cucbell.net.RawPeriodRow
import com.acgurl.cucbell.net.RawProfileRow
import com.acgurl.cucbell.net.RawScheduleRow
import com.acgurl.cucbell.net.RawTermConfigRow
import com.acgurl.cucbell.net.RawTermRow
import kotlinx.serialization.Serializable

/**
 * 教务课表归一化（v2.0 D11，对照引擎 normalize/timetable.js 同构翻译）。
 * 输出模型字段名与引擎 CLI --json 输出一致，供 golden test 逐字段比对（§5.5）。
 */

// ---- 归一化模型 ----

@Serializable
data class Term(
    val code: String? = null,
    val name: String? = null,
    val academicYear: String? = null,
    val semester: Double? = null,
)

@Serializable
data class Period(
    val index: Int? = null,
    val name: String? = null,
    val start: String? = null,
    val end: String? = null,
)

@Serializable
data class Slot(
    val key: String? = null,
    val courseCode: String? = null,
    val sectionNumber: String? = null,
    val courseName: String? = null,
    val displayName: String? = null,
    val subItem: String? = null,
    val credits: Double? = null,
    val hours: Double? = null,
    val weekday: Int? = null,
    val startPeriod: Int? = null,
    val endPeriod: Int? = null,
    val weeks: List<Int>? = null,
    val weekText: String? = null,
    val location: String? = null,
    val campus: String? = null,
    val building: String? = null,
    val teachers: List<String> = emptyList(),
    val classes: List<String> = emptyList(),
    val category: String? = null,
    val nature: String? = null,
    val isAdjusted: Boolean = false,
    val isMinor: Boolean = false,
    val teachingClassId: String? = null,
    val term: String? = null,
)

@Serializable
data class CourseGroup(
    val courseCode: String? = null,
    val sectionNumber: String? = null,
    val courseName: String? = null,
    val displayName: String? = null,
    val credits: Double? = null,
    val hours: Double? = null,
    val teachers: List<String> = emptyList(),
    val category: String? = null,
    val nature: String? = null,
    val slots: List<Slot> = emptyList(),
)

@Serializable
data class Adjustment(
    val key: String? = null,
    val courseCode: String? = null,
    val courseName: String? = null,
    val sectionNumber: String? = null,
    val teachingClassId: String? = null,
    val type: String,
    val typeLabel: String,
    val appliedAt: String? = null,
    val from: AdjustmentSide,
    val to: AdjustmentSide,
)

@Serializable
data class AdjustmentSide(
    val weekday: Int? = null,
    val weeks: List<Int>? = null,
    val weekText: String? = null,
    val startPeriod: Int? = null,
    val endPeriod: Int? = null,
    val location: String? = null,
    val teachers: List<String> = emptyList(),
)

@Serializable
data class TermConfig(
    val totalWeeks: Int? = null,
    val teachingWeeks: Int? = null,
    val termStart: String? = null,
    val morningPeriods: Int? = null,
    val afternoonPeriods: Int? = null,
    val eveningPeriods: Int? = null,
)

@Serializable
data class StudentProfile(
    val studentId: String? = null,
    val name: String? = null,
    val college: String? = null,
    val major: String? = null,
    val className: String? = null,
)

// ---- 纯函数（对齐引擎 util.js / normalize/timetable.js）----

/** SKZC 周次位串 → 周次数字数组（含单双周），非 01 串返回 null。 */
fun parseWeekBits(bits: String?): List<Int>? {
    if (bits == null || bits.isEmpty() || !bits.all { it == '0' || it == '1' }) return null
    val weeks = mutableListOf<Int>()
    bits.forEachIndexed { index, char -> if (char == '1') weeks.add(index + 1) }
    return weeks
}

/** 教师列表分隔符：中英文逗号/顿号（对齐引擎 splitList）。 */
fun splitList(value: String?): List<String> {
    if (value == null) return emptyList()
    return value.split(",", "，", "、").map { it.trim() }.filter { it.isNotEmpty() }
}

fun toNumberOrNull(value: String?): Double? {
    if (value == null) return null
    return value.toDoubleOrNull()
}

/** 引擎 toNumber 对 Int 字段的语义（util.js toNumber：Number(null)=0、Number('')=0、非法→null）。 */
fun jsToNumberInt(value: Any?): Int? = when (value) {
    null -> 0
    is Int -> value
    is String -> if (value.isEmpty()) 0 else value.toIntOrNull()
    is Number -> value.toInt()
    else -> value.toString().toIntOrNull()
}

/** JS `value || null` 语义：空字符串/无值 → null（引擎对空字段一律回落 null）。 */
fun nullIfBlank(value: String?): String? = value?.takeIf { it.isNotEmpty() }

fun normalizeTermRow(row: RawTermRow): Term = Term(
    code = row.DM,
    name = row.MC,
    academicYear = nullIfBlank(row.xnDm),
    semester = row.xqDm?.let { toNumberOrNull(it) },
)

fun normalizePeriodRow(row: RawPeriodRow): Period = Period(
    index = row.dm,
    name = nullIfBlank(row.mc) ?: nullIfBlank(row.mcJc) ?: row.dm?.toString(),
    start = row.startTime,
    end = row.endTime,
)

fun normalizeScheduleRow(row: RawScheduleRow): Slot {
    val subItem = nullIfBlank(row.subItem)
    val displayName = if (subItem != null) "${row.courseName ?: ""}(${subItem})" else row.courseName
    return Slot(
        key = listOf(
            row.courseCode.orEmpty(),
            row.sectionNumber.orEmpty(),
            row.weekday?.toString().orEmpty(),
            row.startPeriod?.toString().orEmpty(),
            row.endPeriod?.toString().orEmpty(),
            row.weekBits.orEmpty(),
            row.location.orEmpty(),
        ).joinToString("|"),
        courseCode = nullIfBlank(row.courseCode),
        sectionNumber = nullIfBlank(row.sectionNumber),
        courseName = nullIfBlank(row.courseName),
        displayName = displayName,
        subItem = subItem,
        credits = toNumberOrNull(row.credits),
        hours = toNumberOrNull(row.hours),
        weekday = row.weekday,
        startPeriod = row.startPeriod,
        endPeriod = row.endPeriod,
        weeks = parseWeekBits(row.weekBits),
        weekText = nullIfBlank(row.weekText),
        location = nullIfBlank(row.location),
        campus = nullIfBlank(row.campus),
        building = nullIfBlank(row.building),
        teachers = splitList(row.teachers),
        classes = splitList(row.classes),
        category = nullIfBlank(row.category),
        nature = nullIfBlank(row.nature),
        isAdjusted = row.adjusted?.let { it != 0 } ?: true,
        isMinor = row.minor?.let { it !in listOf("01", "1") && it.isNotEmpty() } ?: false,
        teachingClassId = nullIfBlank(row.teachingClassId),
        term = nullIfBlank(row.term),
    )
}

fun compareSlots(a: Slot, b: Slot): Int {
    if ((a.weekday ?: 0) != (b.weekday ?: 0)) return (a.weekday ?: 0) - (b.weekday ?: 0)
    if ((a.startPeriod ?: 0) != (b.startPeriod ?: 0)) return (a.startPeriod ?: 0) - (b.startPeriod ?: 0)
    return (a.displayName ?: "").compareTo(b.displayName ?: "")
}

fun dedupeSlots(slots: List<Slot>): List<Slot> {
    val seen = mutableSetOf<String>()
    val out = mutableListOf<Slot>()
    for (slot in slots) {
        val key = slot.key ?: continue
        if (seen.add(key)) out.add(slot)
    }
    return out
}

fun groupCourses(slots: List<Slot>): List<CourseGroup> {
    val groups = LinkedHashMap<String, CourseGroup>()
    for (slot in slots) {
        val key = "${slot.courseCode}|${slot.sectionNumber}"
        val group = groups.getOrPut(key) {
            CourseGroup(
                courseCode = slot.courseCode,
                sectionNumber = slot.sectionNumber,
                courseName = slot.courseName,
                displayName = slot.displayName,
                credits = slot.credits,
                hours = slot.hours,
                teachers = slot.teachers,
                category = slot.category,
                nature = slot.nature,
            )
        }
        groups[key] = group.copy(slots = group.slots + slot)
    }
    return groups.values.sortedBy { it.displayName.orEmpty() }
}

private val ADJUSTMENT_LABELS = mapOf(
    "adjust" to "调课",
    "cancel" to "停课",
    "makeup" to "补课",
)

fun normalizeAdjustment(row: RawAdjustRow): Adjustment {
    val type = when (row.typeDm) {
        "01" -> "adjust"
        "02" -> "cancel"
        else -> "makeup"
    }
    return Adjustment(
        key = nullIfBlank(row.wid),
        courseCode = nullIfBlank(row.courseCode),
        courseName = nullIfBlank(row.courseName),
        sectionNumber = nullIfBlank(row.sectionNumber),
        teachingClassId = nullIfBlank(row.teachingClassId),
        type = type,
        typeLabel = ADJUSTMENT_LABELS[type] ?: type,
        appliedAt = row.appliedAt,
        from = AdjustmentSide(
            weekday = jsToNumberInt(row.fromWeekday),
            weeks = parseWeekBits(row.fromWeekBits),
            weekText = nullIfBlank(row.fromWeekText),
            startPeriod = jsToNumberInt(row.fromStartPeriod),
            endPeriod = jsToNumberInt(row.fromEndPeriod),
            location = nullIfBlank(row.fromLocation),
            teachers = splitList(row.fromTeachers),
        ),
        to = AdjustmentSide(
            weekday = jsToNumberInt(row.toWeekday),
            weeks = parseWeekBits(row.toWeekBits),
            weekText = nullIfBlank(row.toWeekText),
            startPeriod = jsToNumberInt(row.toStartPeriod),
            endPeriod = jsToNumberInt(row.toEndPeriod),
            location = nullIfBlank(row.toLocation),
            teachers = splitList(row.toTeachers),
        ),
    )
}

fun normalizeTermConfig(row: RawTermConfigRow?): TermConfig {
    val morning = row?.morningPeriods ?: 4
    val afternoon = row?.afternoonPeriods ?: 4
    val evening = row?.eveningPeriods ?: 4
    return TermConfig(
        totalWeeks = row?.totalWeeks,
        teachingWeeks = row?.teachingWeeks,
        termStart = nullIfBlank(row?.termStart)?.take(10),
        morningPeriods = morning,
        afternoonPeriods = afternoon,
        eveningPeriods = evening,
    )
}

/** 学籍档案（自用场景不脱敏，设计 §5.5 有意差异；空字段回落对齐引擎 || 语义）。 */
fun normalizeProfileRow(row: RawProfileRow?): StudentProfile = StudentProfile(
    studentId = nullIfBlank(row?.studentId),
    name = nullIfBlank(row?.name),
    college = nullIfBlank(row?.collegeCode) ?: nullIfBlank(row?.college),
    major = nullIfBlank(row?.majorCode) ?: nullIfBlank(row?.major),
    className = nullIfBlank(row?.classCode) ?: nullIfBlank(row?.className),
)
