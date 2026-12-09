package com.acgurl.cucbell.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 诊断包的输入：全部是本机读到的非敏感事实，由调用方收集。 */
data class DiagnosticsSnapshot(
    val versionName: String,
    val versionCode: Int,
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val generatedAtEpoch: Long,
    val settings: List<Pair<String, String>>,
    val sync: List<Pair<String, String>>,
    val reminders: List<Pair<String, String>>,
    val recentLog: String,
    val crashReports: List<String>,
)

/**
 * 诊断包文本组装（纯函数）：分节输出，便于一眼看到「哪一节出了问题」。
 * 每一行都再过一遍 [DiagnosticsSanitizer]，就算调用方漏了一处也不会把凭据带出去。
 */
object DiagnosticsReport {

    private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun build(snapshot: DiagnosticsSnapshot, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val text = buildString {
            appendLine("轻传（CUC Lite）诊断信息")
            appendLine("生成时间：${TIME_FORMAT.format(Instant.ofEpochMilli(snapshot.generatedAtEpoch).atZone(zoneId))}")
            appendLine("版本：${snapshot.versionName} (${snapshot.versionCode})")
            appendLine(
                "设备：${snapshot.manufacturer} ${snapshot.model} · " +
                    "Android ${snapshot.androidRelease} (SDK ${snapshot.sdkInt})",
            )
            appendSection("设置", snapshot.settings)
            appendSection("同步", snapshot.sync)
            appendSection("提醒", snapshot.reminders)
            appendLine()
            appendLine("[最近日志]")
            appendLine(snapshot.recentLog.trimEnd().ifEmpty { "（暂无日志）" })
            appendLine()
            appendLine("[最近崩溃]")
            if (snapshot.crashReports.isEmpty()) {
                appendLine("（没有崩溃记录）")
            } else {
                snapshot.crashReports.forEachIndexed { index, report ->
                    if (index > 0) appendLine("---")
                    appendLine(report.trimEnd())
                }
            }
        }
        return DiagnosticsSanitizer.scrub(text)
    }

    private fun StringBuilder.appendSection(title: String, rows: List<Pair<String, String>>) {
        appendLine()
        appendLine("[$title]")
        if (rows.isEmpty()) {
            appendLine("（无）")
            return
        }
        rows.forEach { (name, value) -> appendLine("$name：$value") }
    }
}
