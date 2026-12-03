package com.acgurl.cucbell.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 登录落地判定的纯函数测试（设计 §4.1 v2.0：bkjw 壳页 / 畅课 /user/index / sso 域）。
 */
class LandingDetectorTest {

    // ---------- isBkjwLanding ----------

    @Test
    fun `landing on bkjw shell page`() {
        val url = "https://bkjw.cuc.edu.cn/dtjwapp/sys/wdkb/*default/index.do"
        assertTrue(LandingDetector.isBkjwLanding(url))
    }

    @Test
    fun `landing with query params`() {
        val url = "https://bkjw.cuc.edu.cn/dtjwapp/sys/emaphome/wd/main.do?ticket=ST-123"
        assertTrue(LandingDetector.isBkjwLanding(url))
    }

    @Test
    fun `sso login page is not landing`() {
        assertFalse(LandingDetector.isBkjwLanding("https://sso.cuc.edu.cn/authserver/login"))
    }

    @Test
    fun `sso second factor page is not landing`() {
        assertFalse(LandingDetector.isBkjwLanding("https://sso.cuc.edu.cn/authserver/v2/mfa"))
    }

    @Test
    fun `other bkjw path is not landing`() {
        assertFalse(LandingDetector.isBkjwLanding("https://bkjw.cuc.edu.cn/other/module/index.do"))
    }

    @Test
    fun `other host is not landing`() {
        assertFalse(LandingDetector.isBkjwLanding("https://example.com/dtjwapp/sys/wdkb"))
    }

    @Test
    fun `null and blank are not landing`() {
        assertFalse(LandingDetector.isBkjwLanding(null))
        assertFalse(LandingDetector.isBkjwLanding(""))
        assertFalse(LandingDetector.isBkjwLanding("   "))
    }

    @Test
    fun `malformed url is not landing`() {
        assertFalse(LandingDetector.isBkjwLanding("::::not a url"))
    }

    @Test
    fun `isSsoPage detects sso host`() {
        assertTrue(LandingDetector.isSsoPage("https://sso.cuc.edu.cn/authserver/login"))
        assertFalse(LandingDetector.isSsoPage("https://bkjw.cuc.edu.cn/dtjwapp/x"))
    }

    // ---------- isCoursesLanding ----------

    @Test
    fun `courses user index is landing`() {
        assertTrue(LandingDetector.isCoursesLanding("https://courses.cuc.edu.cn/user/index"))
    }

    @Test
    fun `courses index with trailing path is landing`() {
        assertTrue(LandingDetector.isCoursesLanding("https://courses.cuc.edu.cn/user/index/extra"))
    }

    @Test
    fun `courses login page is not landing`() {
        assertFalse(LandingDetector.isCoursesLanding("https://courses.cuc.edu.cn/login?next=/user/index"))
    }

    @Test
    fun `courses root is not landing`() {
        assertFalse(LandingDetector.isCoursesLanding("https://courses.cuc.edu.cn/"))
    }

    @Test
    fun `other host is not courses landing`() {
        assertFalse(LandingDetector.isCoursesLanding("https://bkjw.cuc.edu.cn/user/index"))
        assertFalse(LandingDetector.isCoursesLanding(null))
    }

    // ---------- isCoursesLoginPage（畅课跳访未免密落地，用于提示用户）----------

    @Test
    fun `courses login entry is login page`() {
        assertTrue(LandingDetector.isCoursesLoginPage("https://courses.cuc.edu.cn/login?next=/user/index"))
    }

    @Test
    fun `courses login subdir is login page`() {
        assertTrue(LandingDetector.isCoursesLoginPage("https://courses.cuc.edu.cn/login/sso"))
    }

    @Test
    fun `courses landing is not login page`() {
        assertFalse(LandingDetector.isCoursesLoginPage("https://courses.cuc.edu.cn/user/index"))
    }

    @Test
    fun `sso login page is not courses login page`() {
        assertFalse(LandingDetector.isCoursesLoginPage("https://sso.cuc.edu.cn/authserver/login"))
    }

    @Test
    fun `null and malformed are not courses login page`() {
        assertFalse(LandingDetector.isCoursesLoginPage(null))
        assertFalse(LandingDetector.isCoursesLoginPage("::::not a url"))
    }
}
