package com.acgurl.cucbell.ui.settings

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.acgurl.cucbell.ui.holdForScreenshot
import com.acgurl.cucbell.ui.theme.CucBellTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 设置页冒烟：「提醒与自检」入口与可调阈值（低余额、流量、免打扰时段）都在可滚动列表里可达。
 *
 * 设置页是 LazyColumn，靠后的条目要滚动后才会被组合出来，所以这里逐个滚到位再断言。
 */
@RunWith(AndroidJUnit4::class)
class SettingsScreenSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun scrollTo(text: String) {
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(text, substring = true))
    }

    @Test
    fun showsReminderCenterEntryAndAdjustableThresholds() {
        composeRule.setContent {
            CucBellTheme(dynamicColor = false) {
                SettingsScreen(onLoggedOut = {}, onOpenReminderCenter = {})
            }
        }

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("早八闹钟策略").fetchSemanticsNodes().isNotEmpty()
        }

        scrollTo("提醒与自检")
        composeRule.onNodeWithText("提醒与自检").assertExists()

        scrollTo("低余额阈值")
        composeRule.onNodeWithText("低于 20 元").assertExists()

        scrollTo("流量不足阈值")
        composeRule.onNodeWithText("剩余 10%").assertExists()

        scrollTo("免打扰时段")
        composeRule.onNodeWithText("22:00 – 08:00").assertExists()

        // 截图停在「提醒与自检」入口附近
        scrollTo("提醒与自检")
        composeRule.holdForScreenshot()
    }
}