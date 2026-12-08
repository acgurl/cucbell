package com.acgurl.cucbell.parsing

import com.acgurl.cucbell.net.RawExamRow
import com.acgurl.cucbell.net.RawExamSummaryRow
import com.acgurl.cucbell.net.RawGradeRow
import com.acgurl.cucbell.net.RawProgramCourseRow
import com.acgurl.cucbell.net.RawProgramGroupRow
import com.acgurl.cucbell.net.RawProgramRow
import com.acgurl.cucbell.net.RawStudentStatusRow
import com.acgurl.cucbell.net.RawUnscheduledCourseRow
import com.acgurl.cucbell.net.RawUnscheduledExamRow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 教务扩展模块归一化模型与纯函数（未排时间课程 / 考试安排 / 成绩 GPA / 学业完成进度 / 培养方案）。
 */

@Serializable
data class UnscheduledCourse(
    val teachingClassId: String? = null,
    val courseCode: String? = null,
    val sectionNumber: String? = null,
    val courseName: String,
    val credits: Double? = null,
    val hours: Double? = null,
    val weekBits: String? = null,
    val weeks: List<Int>? = null,
    val teachers: List<String> = emptyList(),
)

@Serializable
data class ExamItem(
    val id: String,
    val examName: String? = null,
    val courseCode: String? = null,
    val courseName: String,
    val examType: String? = null,
    val date: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val rawTimeDesc: String? = null,
    val room: String? = null,
    val seatNumber: String? = null,
    val invigilator: String? = null,
    val specialReason: String? = null,
    val startAtEpoch: Long? = null,
    val endAtEpoch: Long? = null,
)

@Serializable
data class UnscheduledExamItem(
    val id: String,
    val courseCode: String? = null,
    val courseName: String,
    val teachers: List<String> = emptyList(),
    val invigilator: String? = null,
    val examName: String? = null,
    val credits: Double? = null,
)

@Serializable
data class ExamSnapshot(
    val termCode: String,
    val examBatchName: String? = null,
    val scheduledCount: Int = 0,
    val unscheduledCount: Int = 0,
    val exams: List<ExamItem> = emptyList(),
    val unscheduledExams: List<UnscheduledExamItem> = emptyList(),
    val updatedAt: Long = 0L,
)

@Serializable
data class GradeItem(
    val termCode: String,
    val courseCode: String? = null,
    val courseName: String,
    val sectionNumber: String? = null,
    val scoreText: String? = null,
    val numericScore: Double? = null,
    val gradePoint: Double? = null,
    val credits: Double? = null,
    val hours: Double? = null,
    val category: String? = null,
    val nature: String? = null,
    val examDate: String? = null,
    val isValid: Boolean? = null,
    val isPassed: Boolean? = null,
)

/**
 * 学籍基本信息（白名单字段，不含身份证号、联系方式、照片等敏感项）。
 */
@Serializable
data class StudentStatus(
    val studentId: String? = null,
    val name: String? = null,
    val college: String? = null,
    val major: String? = null,
    val className: String? = null,
    val grade: String? = null,
    val level: String? = null,
    val enrollDate: String? = null,
    val expectedGraduationDate: String? = null,
    val campus: String? = null,
    val politicalStatus: String? = null,
)

@Serializable
data class GpaSummary(
    val courseCount: Int = 0,
    val passedCount: Int = 0,
    val totalCredits: Double = 0.0,
    val earnedCredits: Double = 0.0,
    val gpa: Double? = null,
    val weightedAverageScore: Double? = null,
)

@Serializable
data class TermGradeGroup(
    val termCode: String,
    val grades: List<GradeItem>,
    val summary: GpaSummary,
)

@Serializable
data class AcademicGroupProgress(
    val groupId: String,
    val groupName: String,
    val groupTypeCode: String? = null,
    val groupTypeLabel: String? = null,
    val categoryLabel: String? = null,
    val requiredCredits: Double = 0.0,
    val completedCredits: Double = 0.0,
    val selectedCredits: Double = 0.0,
    val passed: Boolean = false,
)

@Serializable
data class AcademicProgress(
    val studentId: String? = null,
    val programCode: String? = null,
    val programName: String? = null,
    val gradGradeCode: String? = null,
    val termCode: String? = null,
    val requiredCredits: Double = 0.0,
    val completedCredits: Double = 0.0,
    val selectedCredits: Double = 0.0,
    val groups: List<AcademicGroupProgress> = emptyList(),
)

@Serializable
data class ProgramCourse(
    val courseCode: String? = null,
    val courseName: String,
    val credits: Double? = null,
    val hours: Double? = null,
    val nature: String? = null,
    val groupId: String? = null,
    val groupName: String? = null,
    val termCode: String? = null,
    val termDisplay: String? = null,
    val department: String? = null,
)

object AcademicNormalizer {

    private val DATE_RE = Regex("""(\d{4})[-/](\d{1,2})[-/](\d{1,2})""")
    private val TIME_RANGE_RE = Regex("""(\d{1,2}):(\d{2})\s*[-~～至]\s*(\d{1,2}):(\d{2})""")
    private val SINGLE_TIME_RE = Regex("""(\d{1,2}):(\d{2})""")
    private val DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")

    data class ParsedExamTime(
        val date: String? = null,
        val startTime: String? = null,
        val endTime: String? = null,
        val startAtEpoch: Long? = null,
        val endAtEpoch: Long? = null,
    )

    fun normalizeUnscheduledCourse(row: RawUnscheduledCourseRow): UnscheduledCourse? {
        val name = row.courseName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val bits = nullIfBlank(row.weekBits)
        return UnscheduledCourse(
            teachingClassId = nullIfBlank(row.teachingClassId),
            courseCode = nullIfBlank(row.courseCode),
            sectionNumber = nullIfBlank(row.sectionNumber),
            courseName = name,
            credits = row.credits.doubleOrNullSafe(),
            hours = row.hours.doubleOrNullSafe(),
            weekBits = bits,
            weeks = parseWeekBits(bits),
            teachers = splitList(row.teachers),
        )
    }

    fun normalizeExamRow(
        row: RawExamRow,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ExamItem? {
        val name = row.courseName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parsed = parseExamTimeRange(row.examDate, row.examTimeDesc, zoneId)
        val code = nullIfBlank(row.courseCode)
        val examName = nullIfBlank(row.examName)
        val id = listOf(
            code.orEmpty(),
            name,
            parsed.date.orEmpty(),
            parsed.startTime.orEmpty(),
            examName.orEmpty(),
        ).joinToString("|")
        return ExamItem(
            id = id,
            examName = examName,
            courseCode = code,
            courseName = name,
            examType = nullIfBlank(row.examType),
            date = parsed.date,
            startTime = parsed.startTime,
            endTime = parsed.endTime,
            rawTimeDesc = nullIfBlank(row.examTimeDesc) ?: nullIfBlank(row.examDate),
            room = nullIfBlank(row.room),
            seatNumber = row.seatNumber.textOrNull(),
            invigilator = nullIfBlank(row.invigilator),
            specialReason = nullIfBlank(row.specialReason),
            startAtEpoch = parsed.startAtEpoch,
            endAtEpoch = parsed.endAtEpoch,
        )
    }

    fun normalizeUnscheduledExamRow(row: RawUnscheduledExamRow): UnscheduledExamItem? {
        val name = row.courseName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val code = nullIfBlank(row.courseCode)
        val examName = nullIfBlank(row.examName)
        val id = "${code.orEmpty()}|$name|${examName.orEmpty()}"
        return UnscheduledExamItem(
            id = id,
            courseCode = code,
            courseName = name,
            teachers = splitList(row.teachers),
            invigilator = nullIfBlank(row.invigilator),
            examName = examName,
            credits = row.credits.doubleOrNullSafe(),
        )
    }

    fun buildExamSnapshot(
        termCode: String,
        examRows: List<RawExamRow>,
        unscheduledRows: List<RawUnscheduledExamRow>,
        summaryRow: RawExamSummaryRow?,
        updatedAt: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ExamSnapshot {
        val exams = examRows.mapNotNull { normalizeExamRow(it, zoneId) }
            .sortedWith(compareBy<ExamItem, Long?>(nullsLast()) { it.startAtEpoch }.thenBy { it.courseName })
        val unscheduled = unscheduledRows.mapNotNull(::normalizeUnscheduledExamRow)
            .sortedBy { it.courseName }
        return ExamSnapshot(
            termCode = termCode,
            examBatchName = nullIfBlank(summaryRow?.examName)
                ?: exams.firstOrNull { !it.examName.isNullOrBlank() }?.examName
                ?: unscheduled.firstOrNull { !it.examName.isNullOrBlank() }?.examName,
            scheduledCount = summaryRow?.scheduledCount.intOrNullSafe() ?: exams.size,
            unscheduledCount = summaryRow?.unscheduledCount.intOrNullSafe() ?: unscheduled.size,
            exams = exams,
            unscheduledExams = unscheduled,
            updatedAt = updatedAt,
        )
    }

    /**
     * 解析教务考试日期与时间段：
     * 支持 `"2026-12-20"` + `"2026-12-20 09:00-11:00"` / `"09:00-11:00"` / `"09:00~11:00"`。
     */
    fun parseExamTimeRange(
        dateRaw: String?,
        timeTextRaw: String?,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ParsedExamTime {
        val dateText = dateRaw?.trim().orEmpty()
        val timeText = timeTextRaw?.trim().orEmpty()
        val parsedDate = extractDate(dateText) ?: extractDate(timeText)
        val formattedDate = parsedDate?.format(DATE_FMT)

        val rangeMatch = TIME_RANGE_RE.find(timeText) ?: TIME_RANGE_RE.find(dateText)
        var startLocalTime: LocalTime? = null
        var endLocalTime: LocalTime? = null
        if (rangeMatch != null) {
            startLocalTime = safeLocalTime(rangeMatch.groupValues[1], rangeMatch.groupValues[2])
            endLocalTime = safeLocalTime(rangeMatch.groupValues[3], rangeMatch.groupValues[4])
        } else {
            val singleMatch = SINGLE_TIME_RE.find(timeText)
            if (singleMatch != null) {
                startLocalTime = safeLocalTime(singleMatch.groupValues[1], singleMatch.groupValues[2])
            }
        }

        val startAtEpoch = if (parsedDate != null && startLocalTime != null) {
            LocalDateTime.of(parsedDate, startLocalTime).atZone(zoneId).toInstant().toEpochMilli()
        } else {
            null
        }
        val endAtEpoch = if (parsedDate != null && endLocalTime != null) {
            LocalDateTime.of(parsedDate, endLocalTime).atZone(zoneId).toInstant().toEpochMilli()
        } else if (startAtEpoch != null) {
            startAtEpoch + 2L * 3_600_000L
        } else {
            null
        }

        return ParsedExamTime(
            date = formattedDate,
            startTime = startLocalTime?.format(TIME_FMT),
            endTime = endLocalTime?.format(TIME_FMT),
            startAtEpoch = startAtEpoch,
            endAtEpoch = endAtEpoch,
        )
    }

    fun normalizeGradeRow(row: RawGradeRow): GradeItem? {
        val name = row.courseName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val scoreText = row.score.textOrNull()
        val validFlag = row.validFlag.booleanFlagOrNull()
        val passedFlag = row.passedFlag.booleanFlagOrNull()
        return GradeItem(
            termCode = row.termCode?.trim().orEmpty().ifEmpty { "未知学期" },
            courseCode = nullIfBlank(row.courseCode),
            courseName = name,
            sectionNumber = nullIfBlank(row.sectionNumber),
            scoreText = scoreText,
            numericScore = row.score.doubleOrNullSafe(),
            gradePoint = row.gradePoint.doubleOrNullSafe(),
            credits = row.credits.doubleOrNullSafe(),
            hours = row.hours.doubleOrNullSafe(),
            category = nullIfBlank(row.categoryDisplay) ?: nullIfBlank(row.categoryCode),
            nature = nullIfBlank(row.natureDisplay) ?: nullIfBlank(row.natureCode),
            examDate = nullIfBlank(row.examDate),
            isValid = validFlag,
            isPassed = passedFlag,
        )
    }

    /**
     * 学籍基本信息（xjxxbg）。
     * 只保留白名单字段；上游未返回任何可识别字段时返回 null。
     */
    fun normalizeStudentStatus(row: RawStudentStatusRow?): StudentStatus? {
        if (row == null) return null
        val status = StudentStatus(
            studentId = nullIfBlank(row.studentId?.trim()),
            name = nullIfBlank(row.name?.trim()),
            college = nullIfBlank(row.collegeDisplay?.trim())
                ?: nullIfBlank(row.collegeDisplayAlt?.trim())
                ?: nullIfBlank(row.college?.trim()),
            major = nullIfBlank(row.majorDisplay?.trim())
                ?: nullIfBlank(row.majorDisplayAlt?.trim())
                ?: nullIfBlank(row.major?.trim()),
            className = nullIfBlank(row.classDisplay?.trim()) ?: nullIfBlank(row.className?.trim()),
            grade = nullIfBlank(row.gradeDisplay?.trim()) ?: nullIfBlank(row.enrollGradeDisplay?.trim()),
            level = nullIfBlank(row.levelDisplay?.trim()),
            enrollDate = nullIfBlank(row.enrollDate?.trim()),
            expectedGraduationDate = nullIfBlank(row.expectedGraduationDate?.trim()),
            campus = nullIfBlank(row.campusDisplay?.trim()),
            politicalStatus = nullIfBlank(row.politicalStatusDisplay?.trim()),
        )
        val hasAny = listOf(
            status.studentId, status.name, status.college, status.major, status.className,
            status.grade, status.level, status.enrollDate, status.expectedGraduationDate,
            status.campus, status.politicalStatus,
        ).any { it != null }
        return status.takeIf { hasAny }
    }

    /** 挂科门数：明确未通过，或百分制低于 60；无成绩/无判定的课程不计入。 */
fun countFailedCourses(grades: List<GradeItem>): Int =
    grades.count { it.isPassed == false || (it.numericScore != null && it.numericScore < 60.0) }

fun computeGpaSummary(grades: List<GradeItem>): GpaSummary {
        val valid = grades.filter { it.isValid != false }
        var totalCredits = 0.0
        var earnedCredits = 0.0
        var gpaNumerator = 0.0
        var gpaCredits = 0.0
        var scoreNumerator = 0.0
        var scoreCredits = 0.0
        var passedCount = 0

        for (item in valid) {
            val credits = item.credits ?: 0.0
            if (credits > 0.0) {
                totalCredits += credits
            }
            val passed = item.isPassed ?: ((item.gradePoint ?: 0.0) > 0.0)
            if (passed) {
                passedCount++
                if (credits > 0.0) earnedCredits += credits
            }
            val gp = item.gradePoint
            if (credits > 0.0 && gp != null) {
                gpaNumerator += gp * credits
                gpaCredits += credits
            }
            val num = item.numericScore
            if (credits > 0.0 && num != null) {
                scoreNumerator += num * credits
                scoreCredits += credits
            }
        }

        return GpaSummary(
            courseCount = valid.size,
            passedCount = passedCount,
            totalCredits = totalCredits,
            earnedCredits = earnedCredits,
            gpa = if (gpaCredits > 0.0) gpaNumerator / gpaCredits else null,
            weightedAverageScore = if (scoreCredits > 0.0) scoreNumerator / scoreCredits else null,
        )
    }

    fun groupGradesByTerm(grades: List<GradeItem>): List<TermGradeGroup> {
        if (grades.isEmpty()) return emptyList()
        return grades.groupBy { it.termCode }
            .entries
            .sortedByDescending { it.key }
            .map { (term, items) ->
                TermGradeGroup(
                    termCode = term,
                    grades = items,
                    summary = computeGpaSummary(items),
                )
            }
    }

    fun normalizeAcademicGroup(
        row: RawProgramGroupRow,
        fallbackSelectedCredits: Double? = null,
    ): AcademicGroupProgress? {
        val name = row.groupName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val id = row.groupId?.trim()?.takeIf { it.isNotEmpty() } ?: name
        val rawSelected = row.selectedCredits.doubleOrNullSafe() ?: 0.0
        val selected = fallbackSelectedCredits ?: rawSelected
        return AcademicGroupProgress(
            groupId = id,
            groupName = name,
            groupTypeCode = nullIfBlank(row.groupTypeCode),
            groupTypeLabel = nullIfBlank(row.groupTypeDisplay),
            categoryLabel = nullIfBlank(row.courseCategoryDisplay),
            requiredCredits = row.requiredCredits.doubleOrNullSafe() ?: 0.0,
            completedCredits = row.completedCredits.doubleOrNullSafe() ?: 0.0,
            selectedCredits = selected,
            passed = row.passedFlag.booleanFlagOrNull() == true,
        )
    }

    fun normalizeAcademicProgram(
        program: RawProgramRow,
        termCode: String?,
        groups: List<AcademicGroupProgress>,
        totalSelectedCredits: Double? = null,
    ): AcademicProgress = AcademicProgress(
        studentId = nullIfBlank(program.studentId),
        programCode = nullIfBlank(program.programCode),
        programName = nullIfBlank(program.programName),
        gradGradeCode = nullIfBlank(program.gradGradeCode),
        termCode = termCode,
        requiredCredits = program.requiredCredits.doubleOrNullSafe() ?: 0.0,
        completedCredits = program.completedCredits.doubleOrNullSafe() ?: 0.0,
        selectedCredits = totalSelectedCredits ?: program.selectedCredits.doubleOrNullSafe() ?: 0.0,
        groups = groups,
    )

    fun normalizeProgramCourse(row: RawProgramCourseRow): ProgramCourse? {
        val name = row.courseName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return ProgramCourse(
            courseCode = nullIfBlank(row.courseCode),
            courseName = name,
            credits = row.credits.doubleOrNullSafe(),
            hours = row.hours.doubleOrNullSafe(),
            nature = nullIfBlank(row.natureDisplay),
            groupId = nullIfBlank(row.groupId),
            groupName = nullIfBlank(row.groupName),
            termCode = nullIfBlank(row.termCode),
            termDisplay = nullIfBlank(row.termDisplay),
            department = nullIfBlank(row.departmentDisplay),
        )
    }

    private fun extractDate(text: String): LocalDate? {
        val match = DATE_RE.find(text) ?: return null
        val y = match.groupValues[1].toIntOrNull() ?: return null
        val m = match.groupValues[2].toIntOrNull() ?: return null
        val d = match.groupValues[3].toIntOrNull() ?: return null
        return runCatching { LocalDate.of(y, m, d) }.getOrNull()
    }

    private fun safeLocalTime(hourRaw: String, minRaw: String): LocalTime? {
        val h = hourRaw.toIntOrNull() ?: return null
        val m = minRaw.toIntOrNull() ?: return null
        return runCatching { LocalTime.of(h, m) }.getOrNull()
    }
}

private fun JsonPrimitive?.textOrNull(): String? {
    val content = this?.contentOrNull?.trim() ?: return null
    return content.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

private fun JsonPrimitive?.doubleOrNullSafe(): Double? {
    if (this == null) return null
    return doubleOrNull ?: contentOrNull?.trim()?.toDoubleOrNull()
}

private fun JsonPrimitive?.intOrNullSafe(): Int? {
    if (this == null) return null
    return intOrNull ?: contentOrNull?.trim()?.toDoubleOrNull()?.toInt()
}

private fun JsonPrimitive?.booleanFlagOrNull(): Boolean? {
    val raw = textOrNull() ?: return null
    return when (raw.lowercase()) {
        "1", "true", "是", "通过", "及格", "有效" -> true
        "0", "false", "否", "未通过", "不及格", "无效" -> false
        else -> null
    }
}
