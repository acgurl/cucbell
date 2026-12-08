package com.acgurl.cucbell.parsing

import com.acgurl.cucbell.net.RawExamRow
import com.acgurl.cucbell.net.RawExamSummaryRow
import com.acgurl.cucbell.net.RawGradeRow
import com.acgurl.cucbell.net.RawProgramGroupRow
import com.acgurl.cucbell.net.RawProgramRow
import com.acgurl.cucbell.net.RawUnscheduledCourseRow
import com.acgurl.cucbell.net.RawUnscheduledExamRow
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AcademicNormalizerTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun `parseExamTimeRange parses date and time range accurately`() {
        val parsed = AcademicNormalizer.parseExamTimeRange(
            dateRaw = "2026-12-20",
            timeTextRaw = "2026-12-20 09:00-11:00",
            zoneId = shanghai,
        )
        assertEquals("2026-12-20", parsed.date)
        assertEquals("09:00", parsed.startTime)
        assertEquals("11:00", parsed.endTime)
        val expectedStart = ZonedDateTime.of(2026, 12, 20, 9, 0, 0, 0, shanghai).toInstant().toEpochMilli()
        val expectedEnd = ZonedDateTime.of(2026, 12, 20, 11, 0, 0, 0, shanghai).toInstant().toEpochMilli()
        assertEquals(expectedStart, parsed.startAtEpoch)
        assertEquals(expectedEnd, parsed.endAtEpoch)

        val tildeParsed = AcademicNormalizer.parseExamTimeRange(
            dateRaw = "2026-12-22",
            timeTextRaw = "14:00~16:00",
            zoneId = shanghai,
        )
        assertEquals("14:00", tildeParsed.startTime)
        assertEquals("16:00", tildeParsed.endTime)
    }

    @Test
    fun `buildExamSnapshot sorts exams chronologically and preserves counts`() {
        val snapshot = AcademicNormalizer.buildExamSnapshot(
            termCode = "2026-2027-1",
            examRows = listOf(
                RawExamRow(
                    examName = "期末考试",
                    courseCode = "C002",
                    courseName = "传播学概论",
                    examDate = "2026-12-25",
                    examTimeDesc = "14:00-16:00",
                    room = "一教201",
                    seatNumber = JsonPrimitive(18),
                    invigilator = "李老师",
                ),
                RawExamRow(
                    examName = "期末考试",
                    courseCode = "C001",
                    courseName = "视听语言",
                    examDate = "2026-12-20",
                    examTimeDesc = "09:00-11:00",
                    room = "48教A203",
                    seatNumber = JsonPrimitive("07"),
                ),
            ),
            unscheduledRows = listOf(
                RawUnscheduledExamRow(
                    courseCode = "C003",
                    courseName = "摄影实践",
                    teachers = "王老师",
                    credits = JsonPrimitive(2.0),
                ),
            ),
            summaryRow = RawExamSummaryRow(
                examName = "2026秋期末考试",
                scheduledCount = JsonPrimitive(2),
                unscheduledCount = JsonPrimitive(1),
            ),
            updatedAt = 123456L,
            zoneId = shanghai,
        )

        assertEquals("2026秋期末考试", snapshot.examBatchName)
        assertEquals(2, snapshot.scheduledCount)
        assertEquals(1, snapshot.unscheduledCount)
        assertEquals("视听语言", snapshot.exams[0].courseName)
        assertEquals("07", snapshot.exams[0].seatNumber)
        assertEquals("传播学概论", snapshot.exams[1].courseName)
        assertEquals("18", snapshot.exams[1].seatNumber)
        assertEquals(1, snapshot.unscheduledExams.size)
    }

    @Test
    fun `computeGpaSummary handles mixed numeric and text scores and invalid flags`() {
        val rows = listOf(
            RawGradeRow(
                termCode = "2026-2027-1",
                courseCode = "A1",
                courseName = "课程甲",
                score = JsonPrimitive(90),
                gradePoint = JsonPrimitive(4.0),
                credits = JsonPrimitive(3.0),
                validFlag = JsonPrimitive("1"),
                passedFlag = JsonPrimitive("1"),
            ),
            RawGradeRow(
                termCode = "2026-2027-1",
                courseCode = "A2",
                courseName = "课程乙",
                score = JsonPrimitive("优秀"),
                gradePoint = JsonPrimitive(3.7),
                credits = JsonPrimitive(2.0),
                validFlag = JsonPrimitive(1),
                passedFlag = JsonPrimitive(1),
            ),
            RawGradeRow(
                termCode = "2026-2027-1",
                courseCode = "A3",
                courseName = "无效重修前",
                score = JsonPrimitive(50),
                gradePoint = JsonPrimitive(0.0),
                credits = JsonPrimitive(2.0),
                validFlag = JsonPrimitive("0"),
                passedFlag = JsonPrimitive("0"),
            ),
        )
        val grades = rows.mapNotNull(AcademicNormalizer::normalizeGradeRow)
        val summary = AcademicNormalizer.computeGpaSummary(grades)

        assertEquals(2, summary.courseCount)
        assertEquals(2, summary.passedCount)
        assertEquals(5.0, summary.earnedCredits, 0.001)
        // (4.0*3 + 3.7*2) / 5 = 19.4 / 5 = 3.88
        assertNotNull(summary.gpa)
        assertEquals(3.88, summary.gpa!!, 0.001)
        // 仅课程甲是数值分 90
        assertNotNull(summary.weightedAverageScore)
        assertEquals(90.0, summary.weightedAverageScore!!, 0.001)
    }

    @Test
    fun `normalizeAcademicGroup applies fallback selected credits and normalizeUnscheduledCourse parses weeks`() {
        val groupRow = RawProgramGroupRow(
            groupId = "G1",
            groupName = "专业必修课",
            groupTypeCode = "01",
            groupTypeDisplay = "课组",
            requiredCredits = JsonPrimitive(30),
            completedCredits = JsonPrimitive(24.5),
            selectedCredits = JsonPrimitive(0),
            passedFlag = JsonPrimitive("0"),
        )
        val group = AcademicNormalizer.normalizeAcademicGroup(groupRow, fallbackSelectedCredits = 3.5)
        assertNotNull(group)
        assertEquals(3.5, group!!.selectedCredits, 0.001)
        assertFalse(group.passed)

        val program = AcademicNormalizer.normalizeAcademicProgram(
            program = RawProgramRow(
                studentId = "202600000001",
                programCode = "PYFA1",
                programName = "广播电视学培养方案",
                requiredCredits = JsonPrimitive(150),
                completedCredits = JsonPrimitive(90),
            ),
            termCode = "2026-2027-1",
            groups = listOf(group),
            totalSelectedCredits = 18.0,
        )
        assertEquals(18.0, program.selectedCredits, 0.001)

        val unscheduled = AcademicNormalizer.normalizeUnscheduledCourse(
            RawUnscheduledCourseRow(
                courseCode = "P101",
                courseName = "专业实习",
                credits = JsonPrimitive("2.0"),
                hours = JsonPrimitive(32),
                weekBits = "11110",
                teachers = "张老师,李老师",
                teachingClassId = "JXB1",
            ),
        )
        assertNotNull(unscheduled)
        assertEquals(listOf(1, 2, 3, 4), unscheduled!!.weeks)
        assertEquals(listOf("张老师", "李老师"), unscheduled.teachers)
    }

    @Test
    fun `failed course count treats explicit fail and sub-60 scores as failures`() {
        val grades = listOf(
            GradeItem(termCode = "2026-2027-1", courseName = "通过", numericScore = 85.0, isPassed = true),
            GradeItem(termCode = "2026-2027-1", courseName = "明确挂科", isPassed = false),
            GradeItem(termCode = "2026-2027-1", courseName = "59 分", numericScore = 59.5),
            GradeItem(termCode = "2026-2027-1", courseName = "60 分", numericScore = 60.0),
            GradeItem(termCode = "2026-2027-1", courseName = "无成绩"),
        )
        assertEquals(2, AcademicNormalizer.countFailedCourses(grades))
    }
}
