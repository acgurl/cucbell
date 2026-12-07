package com.acgurl.cucbell.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CucWebViewPolicyTest {

    @Test
    fun `allows cuc root and subdomains`() {
        assertTrue(CucWebViewPolicy.isCucHost("cuc.edu.cn"))
        assertTrue(CucWebViewPolicy.isCucHost("sso.cuc.edu.cn"))
        assertTrue(CucWebViewPolicy.isCucHost("bkjw.cuc.edu.cn"))
        assertTrue(CucWebViewPolicy.isCucHost("COURSES.CUC.EDU.CN"))
    }

    @Test
    fun `rejects lookalike and external hosts`() {
        assertFalse(CucWebViewPolicy.isCucHost(null))
        assertFalse(CucWebViewPolicy.isCucHost("evil-cuc.edu.cn"))
        assertFalse(CucWebViewPolicy.isCucHost("cuc.edu.cn.evil.com"))
        assertFalse(CucWebViewPolicy.isCucHost("example.com"))
    }
}