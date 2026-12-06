package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.AcademicNormalizer
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * 学籍基本信息（xjxxbg）：白名单解析，确认敏感字段不会被带入模型。
 */
class BkjwStudentStatusTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private lateinit var server: MockWebServer
    private lateinit var bkjwClient: BkjwClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        bkjwClient = BkjwClient(UpstreamHttp.newClient(okhttp3.CookieJar.NO_COOKIES, true), origin = server.url("").toString().trimEnd('/'))
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun `studentStatus posts to xjxxbg app and parses whitelisted fields`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"code":"0","datas":{"cxxsjbxx":{"rows":[{
                  "XH":"202600000001","XM":"张三",
                  "YXDM_DISPLAY":"信息与通信工程学院","ZYDM_DISPLAY":"智能科学与技术",
                  "BJDM_DISPLAY":"智能科学与技术2班","XZNJ_DISPLAY":"2026级",
                  "PYCC_DISPLAY":"本科","RXRQ":"2026-09-01","YJBYRQ":"2030-06-30",
                  "XSDQ_DISPLAY":"梆子井校区","ZZMM_DISPLAY":"共青团员",
                  "SFZJH":"110101200801010000","LXDH":"13800000000","JZXF":"某小区"
                }],"totalSize":1,"extParams":{"code":1,"msg":""}}}}
                """.trimIndent(),
            ),
        )

        val row = bkjwClient.studentStatus()
        assertNotNull(row)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/dtjwapp/sys/xjxxbg/modules/xsxxbgsq/cxxsjbxx.do", request.path)

        val status = AcademicNormalizer.normalizeStudentStatus(row)
        assertNotNull(status)
        assertEquals("202600000001", status!!.studentId)
        assertEquals("张三", status.name)
        assertEquals("信息与通信工程学院", status.college)
        assertEquals("智能科学与技术", status.major)
        assertEquals("智能科学与技术2班", status.className)
        assertEquals("2026级", status.grade)
        assertEquals("本科", status.level)
        assertEquals("2026-09-01", status.enrollDate)
        assertEquals("2030-06-30", status.expectedGraduationDate)
        assertEquals("梆子井校区", status.campus)
        assertEquals("共青团员", status.politicalStatus)

        // 白名单之外的上游字段不会出现在序列化后的模型里
        val serialized = json.encodeToString(AcademicNormalizer.normalizeStudentStatus(row)!!)
        listOf("110101200801010000", "13800000000", "某小区", "SFZJH", "LXDH").forEach { leaked ->
            assertEquals("模型不应包含 $leaked", false, serialized.contains(leaked))
        }
    }

    @Test
    fun `normalizeStudentStatus falls back to alternate display fields`() {
        val row = json.decodeFromString<RawStudentStatusRow>(
            """{"XH":"202600000001","TGYXDM_DISPLAY":"备用院系","NDZYMC":"备用专业","BJMC":"备用班级","RXNJ_DISPLAY":"2026"}""",
        )
        val status = AcademicNormalizer.normalizeStudentStatus(row)
        assertEquals("备用院系", status?.college)
        assertEquals("备用专业", status?.major)
        assertEquals("备用班级", status?.className)
        assertEquals("2026", status?.grade)
        assertNull(status?.level)
    }

    @Test
    fun `normalizeStudentStatus returns null for empty rows`() {
        assertNull(AcademicNormalizer.normalizeStudentStatus(null))
        assertNull(AcademicNormalizer.normalizeStudentStatus(RawStudentStatusRow()))
        assertNull(AcademicNormalizer.normalizeStudentStatus(json.decodeFromString<RawStudentStatusRow>("{}")))
        val blankOnly = AcademicNormalizer.normalizeStudentStatus(
            json.decodeFromString<RawStudentStatusRow>("""{"XH":" ","XM":"  "}"""),
        )
        assertNull(blankOnly)
    }

    @Test
    fun `empty rows list yields null without throwing`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":"0","datas":{"cxxsjbxx":{"rows":[],"totalSize":0,"extParams":{"code":1,"msg":""}}}}""",
            ),
        )
        assertNull(bkjwClient.studentStatus())
    }

    @Test(expected = UpstreamException.SessionExpired::class)
    fun `login html throws SessionExpired`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""<html><head><title>统一身份认证</title></head><body><input id="pwdEncryptSalt" value="abc"/></body></html>"""),
        )
        bkjwClient.studentStatus()
    }
}
