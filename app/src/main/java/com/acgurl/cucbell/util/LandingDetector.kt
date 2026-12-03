package com.acgurl.cucbell.util

import java.net.URI

/**
 * 登录落地判定的纯函数（可 JVM 单测，设计 §4.1 v2.0）。
 * 多特征判定降低 CAS 改版风险（设计风险 R3）。
 */
object LandingDetector {

    /** WebView 登录成功落地判定：host == bkjw.cuc.edu.cn 且 path 以 /dtjwapp 开头。 */
    fun isBkjwLanding(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return runCatching {
            val uri = URI(url.trim())
            val host = uri.host?.lowercase()
            val path = uri.path.orEmpty()
            host == "bkjw.cuc.edu.cn" && path.startsWith("/dtjwapp")
        }.getOrDefault(false)
    }

    /** 畅课会话落地判定：host == courses.cuc.edu.cn 且 path 以 /user/index 开头（登录链 302 完成的标志）。 */
    fun isCoursesLanding(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return runCatching {
            val uri = URI(url.trim())
            val host = uri.host?.lowercase()
            val path = uri.path.orEmpty()
            host == "courses.cuc.edu.cn" && path.startsWith("/user/index")
        }.getOrDefault(false)
    }

    /** 畅课跳访未免密落地（停在 /login，如 CASTGC 失效或上游要求页面内交互）：
     *  用于更新提示文案，引导用户在页面完成登录。 */
    fun isCoursesLoginPage(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return runCatching {
            val uri = URI(url.trim())
            val host = uri.host?.lowercase()
            val path = uri.path.orEmpty()
            host == "courses.cuc.edu.cn" && path.startsWith("/login")
        }.getOrDefault(false)
    }

    /** 仍停留在统一认证域（可能处于登录页或二次验证页，继续等待用户完成）。 */
    fun isSsoPage(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return runCatching {
            URI(url.trim()).host?.lowercase() == "sso.cuc.edu.cn"
        }.getOrDefault(false)
    }
}

/** 上游端点（与引擎 cas.js/lms.js 常量一致）。 */
object CasEndpoints {
    /** CAS 登录页（service 落教务壳页：登录链 302 自动为教务域种下会话）。 */
    const val CAS_LOGIN_URL =
        "https://sso.cuc.edu.cn/authserver/login" +
            "?service=https%3A%2F%2Fbkjw.cuc.edu.cn%2Fdtjwapp%2Fsys%2Fwdkb%2F*default%2Findex.do"

    /** 畅课登录入口：CASTGC 在手时上游 302 免密换票（设计 §4.1 步骤 5）。 */
    const val LMS_LOGIN_ENTRY_URL = "https://courses.cuc.edu.cn/login?next=/user/index"
}
