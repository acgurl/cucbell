package com.acgurl.cucbell.util

import android.util.Log
import com.acgurl.cucbell.BuildConfig

/**
 * 统一日志工具（设计 §3.3 / §4.6）：
 * - 级别约定：i 正常流程关键节点、w 可恢复降级、e 失败；
 * - Cookie 值、学号等敏感字段不得整串打日志；Release 模式下抑制冗余信息与非安全调试详情。
 * - 在纯 JVM 单测环境 android.util.Log 未 mock 时静默回退，避免 RuntimeException("Method i in android.util.Log not mocked")。
 */
object AppLog {

    private const val TAG_PREFIX = "CucBell."

    /**
     * 诊断落盘出口：由 BellApplication 启动时装入；为空（如单测）时只走 logcat。
     * 这里收到的是原文，脱敏由落盘一侧负责。
     */
    @Volatile
    var sink: AppLogSink? = null

    fun i(tag: String, message: String) {
        sink?.log("I", tag, message, null)
        if (!BuildConfig.DEBUG) return
        runCatching { Log.i("$TAG_PREFIX$tag", message) }
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        sink?.log("W", tag, message, error)
        runCatching {
            if (error != null && BuildConfig.DEBUG) {
                Log.w("$TAG_PREFIX$tag", message, error)
            } else {
                Log.w("$TAG_PREFIX$tag", message)
            }
        }
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        sink?.log("E", tag, message, error)
        runCatching {
            if (error != null && BuildConfig.DEBUG) {
                Log.e("$TAG_PREFIX$tag", message, error)
            } else {
                Log.e("$TAG_PREFIX$tag", message)
            }
        }
    }
}
