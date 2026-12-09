package com.acgurl.cucbell.ui.timetable

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.data.db.PeriodEntity
import com.acgurl.cucbell.data.db.SemesterEntity
import com.acgurl.cucbell.ui.theme.CucBellTheme
import com.acgurl.cucbell.util.Dates
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 周课表左右滑动切周：种子一个以今天为开学日的学期，滑一次应切到第 2 周。
 */
@RunWith(AndroidJUnit4::class)
class TimetableSwipeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val termCode = "ui-swipe-term"

    @After
    fun clearSeededTimetable() {
        runBlocking {
            AppGraph.database.classEventDao().deleteForTerm(termCode)
            AppGraph.database.periodDao().deleteForTerm(termCode)
            AppGraph.database.semesterDao().clearAll()
        }
    }

    @Test
    fun swipingLeftMovesToNextWeek() {
        AppGraph.initialize(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext)
        runBlocking {
            AppGraph.database.semesterDao().setCurrentSemester(
                SemesterEntity(
                    xnxqdm = termCode,
                    name = "滑动测试学期",
                    termStart = Dates.today(),
                    totalWeeks = 19,
                    teachingWeeks = 17,
                    isCurrent = true,
                ),
            )
            AppGraph.database.periodDao().insertAll(
                listOf(
                    PeriodEntity(
                        xnxqdm = termCode,
                        periodIndex = 1,
                        name = "第 1 节",
                        startTime = "08:00",
                        endTime = "08:45",
                    ),
                ),
            )
        }

        composeRule.setContent {
            CucBellTheme(dynamicColor = false) {
                TimetableScreen()
            }
        }

        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText("第 1 周").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onRoot().performTouchInput { swipeLeft() }

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("第 2 周").fetchSemanticsNodes().isNotEmpty()
        }
    }
}