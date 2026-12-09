package com.acgurl.cucbell.ui.reminders

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.acgurl.cucbell.ui.holdForScreenshot
import com.acgurl.cucbell.ui.theme.CucBellTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 「提醒与自检」页冒烟：空数据下三个分区都能渲染，准时率与即将提醒给出明确的空状态而不是空白。
 */
@RunWith(AndroidJUnit4::class)
class ReminderCenterSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersHealthLatencyAndUpcomingSections() {
        composeRule.setContent {
            CucBellTheme(dynamicColor = false) {
                ReminderCenterScreen(onBack = {}, onOpenLedger = {})
            }
        }

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("即将提醒").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("提醒链路自检").assertExists()
        composeRule.onNodeWithText("提醒准时率").assertExists()
        composeRule.onNodeWithText("还没有投递样本，提醒触发后会自动记录").assertIsDisplayed()
        composeRule.onNodeWithText("未来 7 天没有排定的提醒").assertIsDisplayed()
        composeRule.onNodeWithText("导出诊断信息").assertExists()
        composeRule.holdForScreenshot()
    }
}
