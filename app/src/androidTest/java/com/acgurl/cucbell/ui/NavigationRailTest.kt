package com.acgurl.cucbell.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.acgurl.cucbell.ui.theme.CucBellTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationRailTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun navRailRendersAllFiveMainTabs() {
        composeRule.setContent {
            CucBellTheme(dynamicColor = false) {
                BellNavRail(currentRoute = Routes.HOME, onSelect = {})
            }
        }

        listOf("首页", "课表", "待办", "校园", "设置").forEach { label ->
            composeRule.onNodeWithText(label).assertExists()
        }
    }
}