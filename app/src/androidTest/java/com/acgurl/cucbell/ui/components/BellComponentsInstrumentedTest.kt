package com.acgurl.cucbell.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.acgurl.cucbell.ui.theme.CucBellTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BellComponentsInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun bellCardRendersContent() {
        composeRule.setContent {
            CucBellTheme(dynamicColor = false) {
                BellCard {
                    Text(
                        text = "共享组件",
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }

        composeRule.onNodeWithText("共享组件").assertIsDisplayed()
    }
}