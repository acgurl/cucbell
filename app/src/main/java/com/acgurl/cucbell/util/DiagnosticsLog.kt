package com.acgurl.cucbell.util

import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 日志落盘出口：[AppLog] 把文本交给它，写入与轮转都在后台线程完成。 */
fun interface AppLogSink {
    fun log(level: String, tag: String, message: String, error: Throwable?)
}

/**
 * 诊断文本脱敏（纯函数）。诊断包是用户主动导出、再发给开发者的，
 * 导出前把不该带走的东西再抹一遍：会话凭据与长数字串（学号、手机号）。
 */
object DiagnosticsSanitizer {

    private val SECRET_PATTERN = Regex(
        "(?i)(castgc|jsessionid|_weu|tgc|ticket|sid|token|password|passwd|cookie|authorization)" +
            "\\s*[=:]\\s*[^;\\s,&\"'）]+",
    )
    private val LONG_DIGITS = Regex("\\d{8,}")

    fun scrub(text: String): String = text
        .replace(SECRET_PATTERN) { match -> "${match.groupValues[1]}=<redacted>" }
        .replace(LONG_DIGITS, "<num>")
}

/**
 * 本地诊断日志：应用私有目录里一个有上限的文本文件，外加最近几次崩溃记录。
 *
 * Release 构建不向 logcat 输出 info 日志，也没有任何崩溃上报；别人手机上出了问题，
 * 以前完全没有线索。这里把关键节点、警告、错误和崩溃落到本地，
 * 只有用户在「提醒与自检」里主动导出时才会离开设备。
 */
class DiagnosticsLog(private val logDir: File) : AppLogSink {

    private val file = File(logDir, LOG_FILE_NAME)
    private val lock = Any()
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "cucbell-diagnostics").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }

    init {
        runCatching { logDir.mkdirs() }
    }

    override fun log(level: String, tag: String, message: String, error: Throwable?) {
        val line = formatLine(System.currentTimeMillis(), level, tag, message, error)
        // 进程退出时仍排队的行会被拒绝执行，丢了就丢了，不影响任何功能
        runCatching { executor.execute { appendLine(line) } }
    }

    /** 导出前等队列里的日志落盘；超时返回 false，导出照常进行（只是少最后几行）。 */
    fun flush(timeoutMillis: Long = 2_000L): Boolean = runCatching {
        executor.submit { }.get(timeoutMillis, TimeUnit.MILLISECONDS)
        true
    }.getOrDefault(false)

    fun readRecent(maxChars: Int = MAX_EXPORT_CHARS): String = synchronized(lock) {
        runCatching {
            file.takeIf { it.exists() }?.readText(Charsets.UTF_8).orEmpty().takeLast(maxChars)
        }.getOrDefault("")
    }

    /** 最近的崩溃记录，新的在前。 */
    fun readCrashReports(): List<String> = synchronized(lock) {
        runCatching {
            crashFiles().takeLast(MAX_CRASH_FILES).reversed().map { it.readText(Charsets.UTF_8) }
        }.getOrDefault(emptyList())
    }

    fun clear() {
        runCatching {
            executor.submit {
                synchronized(lock) { logDir.listFiles()?.forEach { it.delete() } }
            }
        }
    }

    /** 接管未捕获异常：先把崩溃同步写进文件，再交还原处理者（系统照常弹崩溃并结束进程）。 */
    fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { writeCrash(thread, throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun writeCrash(thread: Thread, throwable: Throwable) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val text = formatLine(now, "E", "Crash", "未捕获异常，线程 ${thread.name}", throwable)
            File(logDir, "$CRASH_PREFIX$now.txt").writeText(text, Charsets.UTF_8)
            crashFiles().dropLast(MAX_CRASH_FILES).forEach { it.delete() }
        }
    }

    private fun crashFiles(): List<File> =
        logDir.listFiles { candidate -> candidate.name.startsWith(CRASH_PREFIX) }
            .orEmpty()
            .sortedBy { it.name }

    private fun appendLine(line: String) = synchronized(lock) {
        rotateIfNeeded()
        file.appendText(line, Charsets.UTF_8)
    }

    private fun rotateIfNeeded() {
        if (file.length() <= MAX_LOG_BYTES) return
        val tail = file.readText(Charsets.UTF_8).takeLast(MAX_LOG_BYTES / 2)
        // 从第一个完整行开始保留，避免导出时首行是半截
        file.writeText(tail.substringAfter('\n', tail), Charsets.UTF_8)
    }

    companion object {
        const val LOG_FILE_NAME = "app.log"
        const val MAX_LOG_BYTES = 256 * 1024
        const val MAX_EXPORT_CHARS = 40_000

        private const val CRASH_PREFIX = "crash-"
        private const val MAX_CRASH_FILES = 3
        private const val MAX_STACK_FRAMES = 12

        private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS")

        /**
         * 单行格式：`时间 级别/标签 文本`，异常附类名、消息与少量栈帧。
         * 栈帧只含类名、方法名与行号，不含参数值。
         */
        internal fun formatLine(
            nowEpoch: Long,
            level: String,
            tag: String,
            message: String,
            error: Throwable?,
        ): String {
            val time = TIME_FORMAT.format(Instant.ofEpochMilli(nowEpoch).atZone(ZoneId.systemDefault()))
            val head = "$time ${level.firstOrNull() ?: 'I'}/$tag ${DiagnosticsSanitizer.scrub(message)}"
            if (error == null) return head + "\n"
            return buildString {
                append(head).append(" | ").append(error.javaClass.name)
                error.message?.takeIf { it.isNotBlank() }?.let {
                    append(": ").append(DiagnosticsSanitizer.scrub(it))
                }
                append('\n')
                error.stackTrace.take(MAX_STACK_FRAMES).forEach { frame ->
                    append("    at ").append(frame).append('\n')
                }
            }
        }
    }
}
