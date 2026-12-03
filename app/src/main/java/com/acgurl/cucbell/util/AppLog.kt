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

    fun i(tag: String, message: String) {
        if (!BuildConfig.DEBUG) return
        runCatching { Log.i("$TAG_PREFIX$tag", message) }
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        runCatching {
            if (error != null && BuildConfig.DEBUG) {
                Log.w("$TAG_PREFIX$tag", message, error)
            } else {
                Log.w("$TAG_PREFIX$tag", message)
            }
        }
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        runCatching {
            if (error != null && BuildConfig.DEBUG) {
                Log.e("$TAG_PREFIX$tag", message, error)
            } else {
                Log.e("$TAG_PREFIX$tag", message)
            }
        }
    }
}
