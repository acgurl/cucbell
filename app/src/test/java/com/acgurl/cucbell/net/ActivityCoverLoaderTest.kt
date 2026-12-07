package com.acgurl.cucbell.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityCoverLoaderTest {

    @Test
    fun `allows only https campus media urls`() {
        assertTrue(
            isAllowedActivityCoverUrl(
                "https://apps.cuc.edu.cn/media/files/8/b/8ba2c35442d596432b210e76faf5c98b.jpeg",
            ),
        )
        assertTrue(isAllowedActivityCoverUrl("https://apps.cuc.edu.cn/media/x.png?x=1"))
        assertTrue(isAllowedActivityCoverUrl("https://other.cuc.edu.cn/media/x.webp"))
    }

    @Test
    fun `rejects external, cleartext and api urls`() {
        assertFalse(isAllowedActivityCoverUrl(null))
        assertFalse(isAllowedActivityCoverUrl(""))
        assertFalse(isAllowedActivityCoverUrl("https://example.com/media/x.jpg"))
        assertFalse(isAllowedActivityCoverUrl("https://apps.cuc.edu.cn.evil.com/media/x.jpg"))
        assertFalse(isAllowedActivityCoverUrl("http://apps.cuc.edu.cn/media/x.jpg"))
        assertFalse(isAllowedActivityCoverUrl("https://apps.cuc.edu.cn/api/activity/portal/"))
        assertFalse(isAllowedActivityCoverUrl("https://evil-cuc.edu.cn/media/x.jpg"))
    }
}