package com.acgurl.cucbell.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 厂商后台设置页候选测试：品牌匹配与兜底。
 */
class BackgroundAccessTest {

    @Test
    fun `xiaomi family resolves the miui autostart page`() {
        val candidates = BackgroundAccess.vendorBackgroundCandidates("Xiaomi", "Redmi")

        assertEquals(1, candidates.size)
        assertEquals("com.miui.securitycenter", candidates.single().packageName)
    }

    @Test
    fun `honor gets its own pages plus the huawei ones older devices still use`() {
        val packages = BackgroundAccess.vendorBackgroundCandidates("HONOR", "HONOR").map { it.packageName }

        assertTrue("com.hihonor.systemmanager" in packages)
        assertTrue("com.huawei.systemmanager" in packages)
        assertFalse("com.miui.securitycenter" in packages)
    }

    @Test
    fun `unknown brands fall back to nothing`() {
        assertTrue(BackgroundAccess.vendorBackgroundCandidates("Google", "google").isEmpty())
        assertTrue(BackgroundAccess.vendorBackgroundCandidates(null, null).isEmpty())
        assertTrue(BackgroundAccess.vendorBackgroundCandidates("  ", "").isEmpty())
    }

    @Test
    fun `candidates are distinct even when brand repeats manufacturer`() {
        val oppo = BackgroundAccess.vendorBackgroundCandidates("OPPO", "OPPO")

        assertEquals(oppo.size, oppo.distinct().size)
    }
}
