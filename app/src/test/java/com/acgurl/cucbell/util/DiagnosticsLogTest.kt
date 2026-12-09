package com.acgurl.cucbell.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 本地诊断日志测试：脱敏、落盘、轮转与崩溃记录读取。
 */
class DiagnosticsLogTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `scrub removes session secrets and long digit runs`() {
        val raw = "CASTGC=abc.def; JSESSIONID:xyz ticket=ST-9 password=p@ssw0rd 学号 123456789012"

        val scrubbed = DiagnosticsSanitizer.scrub(raw)

        assertFalse(scrubbed.contains("abc.def"))
        assertFalse(scrubbed.contains("p@ssw0rd"))
        assertFalse(scrubbed.contains("ST-9"))
        assertFalse(scrubbed.contains("123456789012"))
        assertTrue(scrubbed.contains("CASTGC=<redacted>"))
        assertTrue(scrubbed.contains("JSESSIONID=<redacted>"))
        assertTrue(scrubbed.contains("<num>"))
        // 文字本身要保留，否则诊断包就没法读了
        assertTrue(scrubbed.contains("学号"))
    }

    @Test
    fun `format line keeps level tag and exception summary`() {
        val line = DiagnosticsLog.formatLine(
            nowEpoch = 1_700_000_000_000L,
            level = "W",
            tag = "Sync",
            message = "同步失败 token=abc",
            error = IllegalStateException("boom"),
        )

        assertTrue(line.contains("W/Sync 同步失败 token=<redacted>"))
        assertTrue(line.contains("IllegalStateException: boom"))
        assertTrue(line.endsWith("\n"))
    }

    @Test
    fun `log lines are written asynchronously and can be read back`() {
        val log = DiagnosticsLog(folder.newFolder("diag"))

        log.log("I", "Sync", "events=12", null)
        assertTrue(log.flush())

        assertTrue(log.readRecent().contains("I/Sync events=12"))
    }

    @Test
    fun `crash reports are read newest first and capped`() {
        val dir = folder.newFolder("diag")
        repeat(5) { index ->
            File(dir, "crash-${1_700_000_000_000L + index}.txt").writeText("crash $index\n")
        }
        File(dir, DiagnosticsLog.LOG_FILE_NAME).writeText("not a crash\n")

        val reports = DiagnosticsLog(dir).readCrashReports()

        assertEquals(listOf("crash 4", "crash 3", "crash 2"), reports.map { it.trim() })
    }

    @Test
    fun `oversized log is rotated down to its newest half`() {
        val dir = folder.newFolder("diag")
        val file = File(dir, DiagnosticsLog.LOG_FILE_NAME)
        val filler = "x".repeat(200) + "\n"
        file.writeText(filler.repeat((DiagnosticsLog.MAX_LOG_BYTES / filler.length) + 40))
        assertTrue(file.length() > DiagnosticsLog.MAX_LOG_BYTES)

        val log = DiagnosticsLog(dir)
        log.log("I", "Sync", "after rotation", null)
        assertTrue(log.flush())

        assertTrue(file.length() <= DiagnosticsLog.MAX_LOG_BYTES / 2 + 200)
        assertTrue(log.readRecent().trimEnd().endsWith("I/Sync after rotation"))
    }
}
