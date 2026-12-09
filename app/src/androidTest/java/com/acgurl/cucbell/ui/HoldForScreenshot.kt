package com.acgurl.cucbell.ui

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry

/**
 * 验收辅助：传入 `-e holdMillis 45000` 时让界面在断言通过后停留指定时长，
 * 期间可以用 `adb shell screencap` 截图；不传参数则立即返回，不影响常规测试。
 *
 * 用阻塞等待而不是 `waitUntil`：后者按测试环境自己的超时语义计时，
 * 与宿主机截图的绝对时刻对不齐，容易在截图之前就判定超时失败。
 */
fun ComposeTestRule.holdForScreenshot() {
    val holdMillis = InstrumentationRegistry.getArguments()
        .getString("holdMillis")
        ?.toLongOrNull()
        ?: return
    Thread.sleep(holdMillis.coerceIn(0L, 180_000L))
}