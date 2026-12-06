package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.LmsCourseDetail
import com.acgurl.cucbell.parsing.normalizeLmsCourses
import com.acgurl.cucbell.parsing.normalizeLmsSemester
import kotlinx.coroutines.test.runTest
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 畅课课程只读接口：我的课程 / 学期 / 单课聚合详情。
 */
class LmsCourseClientTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private lateinit var server: MockWebServer
    private lateinit var lmsClient: LmsClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val cookieStore = CookieStore(MemoryPersistence())
        val readOnlyJar = object : CookieJar {
            override fun loadForRequest(url: HttpUrl): List<Cookie> = cookieStore.loadForRequest(url)
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
        }
        lmsClient = LmsClient(UpstreamHttp.newClient(readOnlyJar, followRedirects = true), origin = server.url("").toString().trimEnd('/'))
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun dispatcher(handler: (RecordedRequest) -> MockResponse): Dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            return when {
                path == LOGIN_PATH -> loginRedirect()
                path == "/user/index" -> MockResponse().setResponseCode(200).setBody("<html>ok</html>")
                else -> handler(request)
            }
        }
    }

    @Test
    fun `myCourses posts json body and normalizes courses without instructor names`() = runTest {
        var body: String? = null
        server.dispatcher = dispatcher { request ->
            body = request.body.readUtf8()
            MockResponse().setResponseCode(200).setBody(
                """
                {"courses":[
                  {"id":11,"name":"高等数学","course_code":"MATH101","credit":"4.0","compulsory":true,
                   "department":{"name":"理学院"},"instructors":[{"name":"某教师"}],
                   "semester":{"id":5,"name":"2026-2027学年第一学期","is_active":true},
                   "course_attributes":{"student_count":120},"study_completeness":35,
                   "url":"https://courses.cuc.edu.cn/course/11"},
                  {"id":12,"name":""},
                  {"name":"缺少 id"}
                ],"total":2,"page":1,"page_size":100}
                """.trimIndent(),
            )
        }

        val response = lmsClient.myCourses(page = 1, pageSize = 100, semesterId = 5L)
        val courses = normalizeLmsCourses(response.courses)

        assertEquals("""{"page":1,"page_size":100,"conditions":{"semester_id":5}}""", body)
        // 原始响应保留上游全部条目（含缺 id / 空名），归一化后才剔除
        assertEquals(3, response.courses?.size)
        assertEquals(1, courses.size)
        val course = courses.first()
        assertEquals(11L, course.id)
        assertEquals("高等数学", course.name)
        assertEquals("MATH101", course.code)
        assertEquals(4.0, course.credit!!, 0.001)
        assertTrue(course.compulsory)
        assertEquals("理学院", course.department)
        assertEquals(5L, course.semesterId)
        assertEquals("2026-2027学年第一学期", course.semesterName)
    }

    @Test
    fun `semesters normalizes name fallback and active flag`() = runTest {
        server.dispatcher = dispatcher {
            MockResponse().setResponseCode(200).setBody(
                """
                {"semesters":[
                  {"id":5,"code":"2026-1","name":"2026-2027学年第一学期","is_active":true},
                  {"id":4,"real_name":"2025-2026学年第二学期"}
                ]}
                """.trimIndent(),
            )
        }

        val semesters = lmsClient.semesters().semesters.orEmpty().map { normalizeLmsSemester(it) }
        assertEquals(2, semesters.size)
        assertEquals("2026-1", semesters[0].code)
        assertTrue(semesters[0].active)
        assertEquals("2025-2026学年第二学期", semesters[1].name)
        assertEquals(false, semesters[1].active)
    }

    @Test
    fun `courseDetail aggregates all sections in parallel`() = runTest {
        server.dispatcher = dispatcher { request ->
            when (request.path) {
                "/api/course/11/score" -> MockResponse().setResponseCode(200).setBody(
                    """{"id":1,"total_score":86.5,"bonus":"2","published":true}""",
                )
                "/api/courses/11/score-items" -> MockResponse().setResponseCode(200).setBody(
                    """{"items":[{"id":1,"name":"平时作业","type":"homework","percentage":"30","scored":true,"weight":1}]}""",
                )
                "/api/courses/11/student/score-item-groups" -> MockResponse().setResponseCode(200).setBody(
                    """{"items":[{"id":9,"name":"平时成绩","percentage":40,"items":[{"id":2,"name":"课堂出勤","scored":false,"is_in_progress":true}]}]}""",
                )
                "/api/course/11/online-video-completeness/score" -> MockResponse().setResponseCode(200).setBody(
                    """{"complete_rate":0.75,"score":15,"rule":[]}""",
                )
                "/api/courses/11/bulletins" -> MockResponse().setResponseCode(200).setBody(
                    """{"bulletins":[{"id":31,"title":"期中安排","created_at":"2026-12-01T02:00:00Z","content":"<p>请带学生证</p>","uploads":[{"id":1,"name":"a.pdf"}]}]}""",
                )
                "/api/courses/11/modules" -> MockResponse().setResponseCode(200).setBody(
                    """{"modules":[{"id":2,"name":"第二章","sort":2,"syllabuses":[{"id":1,"summary":"极限","teaching_week":3}]},{"id":1,"name":"第一章","sort":1}]}""",
                )
                else -> MockResponse().setResponseCode(404)
            }
        }

        val detail: LmsCourseDetail = lmsClient.courseDetail(11L)

        assertTrue(detail.sectionErrors.isEmpty())
        val score = requireNotNull(detail.score)
        assertEquals(86.5, score.totalScore!!, 0.001)
        assertEquals(2.0, score.bonus!!, 0.001)
        assertTrue(score.published)
        assertEquals(1, detail.scoreItems.size)
        assertEquals(30.0, detail.scoreItems[0].percentage!!, 0.001)
        assertEquals(1, detail.scoreGroups.size)
        assertEquals("课堂出勤", detail.scoreGroups[0].items[0].name)
        assertTrue(detail.scoreGroups[0].items[0].inProgress)
        assertEquals(0.75, detail.videoScore!!.completeRate!!, 0.001)
        assertEquals(1, detail.bulletins.size)
        assertEquals("请带学生证", detail.bulletins[0].content)
        assertEquals(1, detail.bulletins[0].uploadCount)
        // 章节按 sort 升序
        assertEquals(listOf("第一章", "第二章"), detail.modules.map { it.name })
        assertEquals("第 3 周", "第 ${detail.modules[1].syllabuses[0].teachingWeek} 周")
    }

    @Test
    fun `courseDetail keeps other sections when one returns upstream failure`() = runTest {
        server.dispatcher = dispatcher { request ->
            when (request.path) {
                // 403 在客户端约定里是「会话失效」，所以这里用 500 + 业务错误体表示单分栏失败
                "/api/course/11/score" -> MockResponse().setResponseCode(500).setBody(
                    """{"message":"无权查看"}""",
                )
                "/api/courses/11/bulletins" -> MockResponse().setResponseCode(200).setBody(
                    """{"bulletins":[{"id":31,"title":"通知"}]}""",
                )
                else -> MockResponse().setResponseCode(200).setBody("""{"items":[],"modules":[]}""")
            }
        }

        val detail = lmsClient.courseDetail(11L)

        assertNull(detail.score)
        assertEquals(1, detail.sectionErrors.size)
        assertTrue(detail.sectionErrors[0].startsWith("课程总分："))
        assertTrue(detail.sectionErrors[0].contains("无权查看"))
        assertEquals(1, detail.bulletins.size)
        assertTrue(detail.scoreItems.isEmpty())
    }

    @Test(expected = UpstreamException.SessionExpired::class)
    fun `courseDetail throws SessionExpired when a section redirects to sso`() = runTest {
        server.dispatcher = dispatcher { request ->
            if (request.path == "/api/courses/11/bulletins") {
                MockResponse().setResponseCode(302)
                    .addHeader("Location", "https://sso.cuc.edu.cn/authserver/login")
            } else {
                MockResponse().setResponseCode(200).setBody("""{"items":[]}""")
            }
        }
        lmsClient.courseDetail(11L)
    }

    @Test
    fun `courseDetail throws SessionExpired after one reauth attempt`() = runTest {
        var loginHits = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == LOGIN_PATH -> {
                        loginHits++
                        loginRedirect()
                    }
                    path == "/user/index" -> MockResponse().setResponseCode(200).setBody("<html>ok</html>")
                    path.startsWith("/api/") -> MockResponse().setResponseCode(401)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val err = runCatching { lmsClient.courseDetail(11L) }.exceptionOrNull()
        assertTrue(err is UpstreamException.SessionExpired)
        // 首次探测 + 至少一次强制重建；各子项并行，各自最多再重建一次，不会无限重试
        assertTrue("loginHits=$loginHits", loginHits in 2..7)
    }

    @Test
    fun `normalizers drop entries without id or name`() {
        assertNull(com.acgurl.cucbell.parsing.normalizeLmsCourse(null))
        assertNull(com.acgurl.cucbell.parsing.normalizeLmsCourse(RawLmsCourse(id = 1L, name = " ")))
        assertNull(com.acgurl.cucbell.parsing.normalizeLmsBulletin(RawLmsBulletin(id = 1L, title = null)))
        assertNull(com.acgurl.cucbell.parsing.normalizeLmsScoreItem(RawLmsScoreItem(id = 1L, name = "")))
        assertNotNull(com.acgurl.cucbell.parsing.normalizeLmsScore(RawLmsScore(published = false)))
    }

    /** 畅课登录入口探测：302 到 /user/index 后落地，才算已建立站内会话。 */
    private fun loginRedirect(): MockResponse = MockResponse()
        .setResponseCode(302)
        .addHeader("Location", "/user/index")

    private companion object {
        const val LOGIN_PATH = "/login?next=/user/index"
    }
}
