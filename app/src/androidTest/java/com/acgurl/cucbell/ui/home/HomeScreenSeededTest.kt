package com.acgurl.cucbell.ui.home

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.ui.holdForScreenshot
import com.acgurl.cucbell.ui.theme.CucBellTheme
import com.acgurl.cucbell.util.Dates
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 首页冒烟：本地课表里有今天的课时，焦点课卡与今日课表时间轴都要能渲染出来。
 * 数据直接写进应用的真实 Room（测试进程与 App 同进程），结束后清掉。
 */
@RunWith(AndroidJUnit4::class)
class HomeScreenSeededTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val termCode = "ui-smoke-term"

    @After
    fun clearSeededEvents() {
        runBlocking { AppGraph.database.classEventDao().deleteForTerm(termCode) }
    }

    @Test
    fun showsTodaysClassesFromLocalCache() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        // 一节 45 分钟后才开始、持续 95 分钟的课：无论几点运行，它都是「下一节」
        val start = LocalDateTime.now(zone).plusMinutes(45).withSecond(0).withNano(0)
        // 临近午夜时这节课会跨到明天，当天时间轴没法表达，直接跳过这次运行
        Assume.assumeTrue(start.toLocalDate() == today && start.plusMinutes(95).toLocalDate() == today)
        val end = start.plusMinutes(95)
        val seeded = ClassEventEntity(
            id = 0L,
            teachingClassId = "ui-smoke-class",
            xnxqdm = termCode,
            courseName = "界面冒烟课程",
            displayName = "界面冒烟课程",
            date = Dates.format(today),
            startTime = Dates.formatTime(start.toLocalTime()),
            endTime = Dates.formatTime(end.toLocalTime()),
            startPeriod = 11,
            endPeriod = 12,
            room = "一教306",
            teacher = null,
            weekNo = 16,
            weekday = today.dayOfWeek.value,
            isAdjusted = false,
        )
        runBlocking { AppGraph.database.classEventDao().insertAll(listOf(seeded)) }

        composeRule.setContent {
            CucBellTheme(dynamicColor = false) {
                HomeScreen(
                    onOpenLedger = {},
                    onOpenTodos = {},
                    onOpenTimetable = {},
                    onNeedsRenew = {},
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText("界面冒烟课程").fetchSemanticsNodes().isNotEmpty()
        }
        // 焦点课卡与今日时间轴各有一处教室，两处都应渲染出来
        composeRule.onAllNodesWithText("一教306").assertCountEquals(2)
        composeRule.holdForScreenshot()
    }
}
