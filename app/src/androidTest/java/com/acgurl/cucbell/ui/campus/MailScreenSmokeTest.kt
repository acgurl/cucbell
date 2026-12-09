package com.acgurl.cucbell.ui.campus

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
 * 校内邮箱冒烟：空态与失败态都能给出明确文案与可操作的「重试 / 关闭」，
 * 不依赖网络与会话，直接渲染页面状态。
 */
@RunWith(AndroidJUnit4::class)
class MailScreenSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun render(state: MailUiState) {
        composeRule.setContent {
            CucBellTheme(dynamicColor = false) {
                MailScreenContent(
                    state = state,
                    onBack = {},
                    onRefresh = {},
                    onSelectFolder = {},
                    onLoadMore = {},
                    onOpenMessage = {},
                    onCloseDetail = {},
                    onRetryDetail = {},
                    onSendSmsCode = {},
                    onSubmitSmsCode = {},
                    onClearError = {},
                    onNeedsRenew = {},
                    onOpenWeb = { _, _ -> },
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("校内邮箱").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun rendersEmptyStateForInbox() {
        render(MailUiState())
        composeRule.onNodeWithText("这里还没有邮件").assertIsDisplayed()
        composeRule.onNodeWithText("下拉刷新可重新拉取文件夹与收件列表").assertIsDisplayed()
        composeRule.holdForScreenshot()
    }

    @Test
    fun rendersBusinessFailureAndSessionExpiredBanner() {
        render(
            MailUiState(
                errorMessage = "邮箱接口返回 HTTP 500",
                sessionExpired = true,
            ),
        )
        composeRule.onNodeWithText("邮箱接口返回 HTTP 500").assertIsDisplayed()
        composeRule.onNodeWithText("部分站点会话已过期，请点击前往无感续期或重登").assertIsDisplayed()
        composeRule.onNodeWithText("重试").assertIsDisplayed()
        composeRule.holdForScreenshot()
    }
}