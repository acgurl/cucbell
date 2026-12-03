package com.acgurl.cucbell.parsing

import com.acgurl.cucbell.net.UpstreamException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IdentityQrNormalizerTest {

    @Test
    fun `extractVueString parses inline Vue data and ignores commented lines`() {
        val parsed = IdentityQrNormalizer.parseIdentityQrPage(SAMPLE_HTML)
        assertTrue(parsed.info.enabled)
        assertEquals("测试同学", parsed.info.user.name)
        assertEquals("209900000001", parsed.info.user.studentId)
        assertEquals("学生/本专科生/测试学院", parsed.info.user.org)
        assertEquals("本专科生", parsed.info.user.category)
        assertEquals("male", parsed.info.user.sex)
        assertEquals("中国传媒大学校园码", parsed.info.helpDesc)
        assertEquals("用于学校大门、宿舍门及图书馆门禁通行", parsed.info.configDesc)
        assertEquals("/authserver/identityQrCode/getExIdentityQrCodePhoto.htl", parsed.photoPath)
        assertFalse(parsed.info.usageLogEnabled)
        assertEquals(2, parsed.info.scenes.size)
        assertEquals("1167033975810387968", parsed.info.scenes[0].id)
        assertEquals("通行·消费·就医", parsed.info.scenes[0].name)
        assertEquals(listOf("可用于学校大门通行", "可用于学校食堂消费"), parsed.info.scenes[0].descriptions)
    }

    @Test
    fun `extractVueString unescapes quotes and backslashes`() {
        val snippet = """
            helpDesc: "中传\"校园码\" \\ 通行",
            configDesc: '单引号\'测试\'',
        """.trimIndent()
        assertEquals("中传\"校园码\" \\ 通行", IdentityQrNormalizer.extractVueString(snippet, "helpDesc"))
        assertEquals("单引号'测试'", IdentityQrNormalizer.extractVueString(snippet, "configDesc"))
    }

    @Test
    fun `parseIdentityQrPage detects disabled status and throws on layout change`() {
        val disabledHtml = SAMPLE_HTML.replace("""enable: "1"""", """enable: "0"""")
        assertFalse(IdentityQrNormalizer.parseIdentityQrPage(disabledHtml).info.enabled)

        val err = runCatching {
            IdentityQrNormalizer.parseIdentityQrPage("<html><body><div>已改版</div></body></html>")
        }.exceptionOrNull()
        assertTrue(err is UpstreamException.UpstreamFailure)
        assertTrue(err?.message.orEmpty().contains("无法解析校园身份二维码页面"))
    }

    @Test
    fun `parseTabList decodes entities falls back sceneDesc and rejects malformed json`() {
        val scenes = IdentityQrNormalizer.parseTabList(
            "[{&quot;operator&quot;:&quot;管理员&quot;,&quot;wid&quot;:&quot;1&quot;,&quot;sceneName&quot;:&quot;测试&quot;,&quot;sceneDesc&quot;:&quot;门禁通行&quot;,&quot;status&quot;:1}]",
        )
        assertEquals(1, scenes.size)
        assertEquals("1", scenes[0].id)
        assertEquals(listOf("门禁通行"), scenes[0].descriptions)

        val invalid = runCatching { IdentityQrNormalizer.parseTabList("{not-json}") }.exceptionOrNull()
        assertTrue(invalid is UpstreamException.UpstreamFailure)

        val notArray = runCatching { IdentityQrNormalizer.parseTabList("""{"a":1}""") }.exceptionOrNull()
        assertTrue(notArray is UpstreamException.UpstreamFailure)
    }

    @Test
    fun `parseDataUrl normalizes mimeType and rejects null or empty payloads`() {
        assertEquals(
            "image/png" to "aGVsbG8=",
            IdentityQrNormalizer.parseDataUrl("  data:image/PNG;base64, aGVs\nbG8=  "),
        )
        assertNull(IdentityQrNormalizer.parseDataUrl("data:image/png;base64,null"))
        assertNull(IdentityQrNormalizer.parseDataUrl("data:image/png;base64,"))
        assertNull(IdentityQrNormalizer.parseDataUrl("not-a-data-url"))
        assertNull(IdentityQrNormalizer.parseDataUrl(null))
    }

    @Test
    fun `resolveScene matches active default, id, exact name or type, and partial description`() {
        val scenes = listOf(
            IdentityQrScene(
                id = "10",
                name = "禁用场景",
                type = "disabled",
                description = "停用",
                descriptions = emptyList(),
                status = 0,
            ),
            IdentityQrScene(
                id = "20",
                name = "通行·消费·就医",
                type = "identity",
                description = "学校大门",
                descriptions = listOf("可用于学校食堂消费"),
                status = 1,
            ),
        )

        assertEquals("20", IdentityQrNormalizer.resolveScene(scenes).id)
        assertEquals("10", IdentityQrNormalizer.resolveScene(scenes, "10").id)
        assertEquals("20", IdentityQrNormalizer.resolveScene(scenes, "IDENTITY").id)
        assertEquals("20", IdentityQrNormalizer.resolveScene(scenes, "食堂消费").id)

        val unknownErr = runCatching { IdentityQrNormalizer.resolveScene(scenes, "不存在") }.exceptionOrNull()
        assertTrue(unknownErr is UpstreamException.UpstreamFailure)
        assertTrue(unknownErr?.message.orEmpty().contains("未找到匹配的二维码场景"))
    }

    companion object {
        val SAMPLE_HTML = """
            <!DOCTYPE html><html><head><title>校园身份二维码</title></head><body>
            <div id="bodyContent"></div>
            <script>
            var app = new Vue({
              el: "#bodyContent",
              data() {
                return {
                  enable: "1",
                  // enable: "0",
                  userName: "测试同学",
                  userId: "209900000001",
                  userOrg: "学生/本专科生/测试学院",
                  helpDesc: "中国传媒大学校园码",
                  configDesc: "用于学校大门、宿舍门及图书馆门禁通行",
                  sex: "0",
                  contextPathHtl: "/authserver/identityQrCode/getExIdentityQrCodePhoto.htl",
                  categoryName: "本专科生",
                  tabList: '[{&quot;callbackField&quot;:&quot;code&quot;,&quot;operator&quot;:&quot;管理员&quot;,&quot;qrcodeType&quot;:&quot;identity&quot;,&quot;sceneDesc&quot;:&quot;可用于学校大门通行&quot;,&quot;sceneDescList&quot;:[&quot;可用于学校大门通行&quot;,&quot;可用于学校食堂消费&quot;],&quot;sceneName&quot;:&quot;通行·消费·就医&quot;,&quot;status&quot;:1,&quot;wid&quot;:&quot;1167033975810387968&quot;},{&quot;qrcodeType&quot;:&quot;library&quot;,&quot;sceneDesc&quot;:&quot;图书馆入馆码&quot;,&quot;sceneDescList&quot;:[&quot;图书馆门禁通行&quot;],&quot;sceneName&quot;:&quot;图书馆&quot;,&quot;status&quot;:0,&quot;wid&quot;:&quot;2000000000000000002&quot;}]',
                  usageLogEnable: "0"
                }
              }
            })
            </script></body></html>
        """.trimIndent()
    }
}
