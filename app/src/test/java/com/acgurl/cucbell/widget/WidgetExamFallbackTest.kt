package com.acgurl.cucbell.widget

import com.acgurl.cucbell.parsing.ExamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 小组件考试回退测试：没有可聚焦的课程时取最近一场未开始的考试。
 */
class WidgetExamFallbackTest {

    private val now = 1_000_000L

    private fun exam(id: String, startEpoch: Long?) =
        ExamItem(id = id, courseName = "课程$id", startAtEpoch = startEpoch)

    @Test
    fun `picks the nearest exam that has not started`() {
        val exams = listOf(
            exam("already-started", now - 1L),
            exam("far", now + 90_000L),
            exam("near", now + 3_000L),
            exam("unscheduled", null),
        )

        assertEquals("near", WidgetCourseState.nearestExam(exams, now)?.id)
    }

    @Test
    fun `an exam starting exactly now counts as started`() {
        assertNull(WidgetCourseState.nearestExam(listOf(exam("now", now)), now))
    }

    @Test
    fun `returns null without any scheduled exam`() {
        assertNull(WidgetCourseState.nearestExam(emptyList(), now))
        assertNull(WidgetCourseState.nearestExam(listOf(exam("unscheduled", null)), now))
    }
}
