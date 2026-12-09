package com.acgurl.cucbell.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 诊断包文本组装测试：分节齐全，且收集阶段漏掉的凭据会在组装时再抹一遍。
 */
class DiagnosticsReportTest {

    private fun snapshot(
        settings: List<Pair<String, String>> = listOf("通知总开关" to "true"),
        recentLog: String = "",
        crashReports: List<String> = emptyList(),
    ) = DiagnosticsSnapshot(
        versionName = "1.18.0",
        versionCode = 34,
        manufacturer = "Google",
        model = "Emulator",
        androidRelease = "16",
        sdkInt = 36,
        generatedAtEpoch = 0L,
        settings = settings,
        sync = listOf("教务最近成功" to "2026-12-08 07:00"),
        reminders = listOf("未来 7 天已排提醒" to "课前 2 · 待办 1 · 考试 0"),
        recentLog = recentLog,
        crashReports = crashReports,
    )

    @Test
    fun `report lists every section`() {
        val report = DiagnosticsReport.build(snapshot())

        assertTrue(report.contains("版本：1.18.0 (34)"))
        assertTrue(report.contains("设备：Google Emulator"))
        assertTrue(report.contains("[设置]"))
        assertTrue(report.contains("通知总开关：true"))
        assertTrue(report.contains("[同步]"))
        assertTrue(report.contains("教务最近成功：2026-12-08 07:00"))
        assertTrue(report.contains("[提醒]"))
        assertTrue(report.contains("课前 2 · 待办 1 · 考试 0"))
        assertTrue(report.contains("[最近日志]"))
        assertTrue(report.contains("（暂无日志）"))
        assertTrue(report.contains("[最近崩溃]"))
        assertTrue(report.contains("（没有崩溃记录）"))
    }

    @Test
    fun `secrets that slipped into collected rows are scrubbed`() {
        val report = DiagnosticsReport.build(
            snapshot(settings = listOf("最近同步错误" to "教务：CASTGC=abc.def ticket=ST-1")),
        )

        assertFalse(report.contains("abc.def"))
        assertFalse(report.contains("ST-1"))
        assertTrue(report.contains("CASTGC=<redacted>"))
    }

    @Test
    fun `log tail and crash reports are appended in order`() {
        val report = DiagnosticsReport.build(
            snapshot(
                recentLog = "12-08 07:00:00.000 I/Sync ok\n",
                crashReports = listOf("crash new\n", "crash old\n"),
            ),
        )

        assertTrue(report.contains("I/Sync ok"))
        assertTrue(report.indexOf("crash new") < report.indexOf("crash old"))
        assertTrue(report.contains("---"))
    }
}
