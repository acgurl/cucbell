package com.acgurl.cucbell.net

import kotlinx.coroutines.test.runTest
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 协议层分支测试（设计 §5.5 / §11.1）：
 * MockWebServer 回放 Bkjw 403 角色初始化三连（验证新旧 _WEU 替换）、
 * 401/loginURL/HTML 登录页/code!=0/extParams!=1、Lms 登录探测与 SessionGuard 探测分级。
 */
class ProtocolClientMockWebServerTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) { saved = json }
    }

    private lateinit var server: MockWebServer
    private lateinit var cookieStore: CookieStore
    private lateinit var bkjwClient: BkjwClient
    private lateinit var lmsClient: LmsClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        cookieStore = CookieStore(MemoryPersistence())
        val businessClient = UpstreamHttp.newClient(cookieStore, followRedirects = true)
        val origin = server.url("").toString().trimEnd('/')
        bkjwClient = BkjwClient(businessClient, origin = origin)
        lmsClient = LmsClient(businessClient, origin = origin)
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun `bkjw 403 triggers role init and replaces flat webview _WEU cookie`() = runTest {
        val host = server.hostName
        cookieStore.importFromWebViewHeader("_WEU=old_weu; GS_SESSIONID=gs1", host)

        // 1. 首次业务请求 403
        server.enqueue(MockResponse().setResponseCode(403))
        // 2. 壳页提取 APPID & XH
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """<html><script>var config = { APPID: "4770397878132218" }; var XH = "202600000001";</script></html>""",
            ),
        )
        // 3. getAppConfig
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"HEADER":{"dropMenu":[{"id":"role_stu","active":true}]}}""",
            ),
        )
        // 4. changeAppRole 换发 Path=/dtjwapp/ 的新 _WEU
        server.enqueue(
            MockResponse().setResponseCode(200)
                .addHeader("Set-Cookie", "_WEU=new_weu; Path=/dtjwapp/")
                .setBody("""{"success":true}"""),
        )
        // 5. 重试业务请求成功
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":"0","datas":{"dqxnxq":{"rows":[{"DM":"2026-2027-1","MC":"2026-2027学年 秋季学期"}]}}}""",
            ),
        )

        val term = bkjwClient.currentTerm()
        assertEquals("2026-2027-1", term.DM)
        assertEquals(5, server.requestCount)

        // 消费前 4 个请求并检查第 5 个请求携带的 Cookie 仅含 new_weu
        repeat(4) { server.takeRequest() }
        val retriedReq = server.takeRequest()
        val cookieHeader = retriedReq.getHeader("Cookie").orEmpty()
        assertTrue("应携带新 _WEU：$cookieHeader", cookieHeader.contains("_WEU=new_weu"))
        assertTrue("不应重复携带旧 _WEU：$cookieHeader", !cookieHeader.contains("old_weu"))
    }

    @Test(expected = UpstreamException.SessionExpired::class)
    fun `bkjw 401 throws SessionExpired`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        bkjwClient.currentTerm()
    }

    @Test(expected = UpstreamException.SessionExpired::class)
    fun `bkjw loginURL throws SessionExpired`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"loginURL":"https://sso.cuc.edu.cn/authserver/login"}"""),
        )
        bkjwClient.currentTerm()
    }

    @Test(expected = UpstreamException.SessionExpired::class)
    fun `bkjw login html throws SessionExpired`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""<html><head><title>统一身份认证</title></head><body><input id="pwdEncryptSalt" value="abc"/></body></html>"""),
        )
        bkjwClient.currentTerm()
    }

    @Test(expected = UpstreamException.SessionExpired::class)
    fun `bkjw 403 followed by 403 shell propagates SessionExpired`() = runTest {
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(MockResponse().setResponseCode(403))
        bkjwClient.currentTerm()
    }

    @Test(expected = UpstreamException.UpstreamFailure::class)
    fun `bkjw nonzero code throws UpstreamFailure`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"code":"500","msg":"系统繁忙"}"""),
        )
        bkjwClient.currentTerm()
    }

    @Test(expected = UpstreamException.UpstreamFailure::class)
    fun `bkjw extParams nonzero throws UpstreamFailure`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":"0","datas":{"dqxnxq":{"rows":[],"extParams":{"code":0,"msg":"无权限"}}}}""",
            ),
        )
        bkjwClient.currentTerm()
    }

    @Test
    fun `lms todos succeeds and retries once when 401 triggers ensureLogin`() = runTest {
        // 1. 首次 ensureLogin -> 302 到 /user/index -> 200
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/user/index"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 2. /api/todos 首次 401
        server.enqueue(MockResponse().setResponseCode(401))
        // 3. 重跑 ensureLogin -> 302 到 /user/index -> 200
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/user/index"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 4. 重试 /api/todos 成功
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"todo_list":[{"id":99,"course_id":1,"course_name":"高数","title":"作业","type":"homework","end_time":"2026-12-06T14:00:00Z","is_locked":false}]}""",
            ),
        )

        val resp = lmsClient.todos()
        assertEquals(1, resp.todoList?.size)
        assertEquals(99L, resp.todoList?.first()?.id)
    }

    @Test(expected = UpstreamException.SessionExpired::class)
    fun `lms login page throws SessionExpired`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""<html><title>统一身份认证</title></html>"""),
        )
        lmsClient.todos()
    }

    @Test
    fun `lms todoDetail fetches activity detail and retries once on 401`() = runTest {
        // 1. ensureLogin
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/user/index"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 2. /api/activities/101 -> 401
        server.enqueue(MockResponse().setResponseCode(401))
        // 3. ensureLogin(force = true)
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/user/index"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 4. retry /api/activities/101 -> 200
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"id":101,"title":"实验一","type":"homework","score_percentage":"30.00","uploads":[{"id":888,"name":"附件.pdf","size":10240,"type":"document"}],"data":{"description":"<p>完成实验报告</p>"}}""",
            ),
        )

        val detail = lmsClient.todoDetail(todoId = 101L, courseId = 10L, type = "homework")
        assertEquals(101L, detail.id)
        assertEquals("完成实验报告", detail.description)
        assertEquals(30.0, detail.scorePercentage!!, 0.001)
        assertEquals(1, detail.uploads.size)
        assertEquals(888L, detail.uploads.first().id)
    }

    @Test
    fun `lms todoDetail falls back to course activities when direct activity returns 404`() = runTest {
        // 1. ensureLogin -> 302 /user/index -> 200
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/user/index"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        // 2. /api/activities/202 -> 404
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"message":"Not Found"}"""))
        // 3. fallback /api/courses/20/activities -> 200
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"activities":[{"id":202,"title":"课程活动","type":"homework","score_percentage":15,"data":{"description":"<p>列表兜底说明</p>"}}]}""",
            ),
        )

        val detail = lmsClient.todoDetail(todoId = 202L, courseId = 20L, type = "homework")
        assertEquals(202L, detail.id)
        assertEquals("列表兜底说明", detail.description)
        assertEquals(15.0, detail.scorePercentage!!, 0.001)
    }

    @Test
    fun `lms todoDetail queries course exams for exam type`() = runTest {
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/user/index"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"exams":[{"id":303,"title":"期中测试","type":"exam","start_time":"2026-12-10T01:00:00Z","end_time":"2026-12-10T03:00:00Z","is_closed":false}]}""",
            ),
        )

        val detail = lmsClient.todoDetail(todoId = 303L, courseId = 30L, type = "exam")
        assertEquals(303L, detail.id)
        assertEquals("期中测试", detail.title)
        assertEquals("exam", detail.type)
    }

    @Test
    fun `lms resolveUploadDownloadUrl captures 302 Location without following redirect`() = runTest {
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/user/index"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        server.enqueue(
            MockResponse().setResponseCode(302)
                .addHeader("Location", "https://media.courses.cuc.edu.cn/download/file/abc?token=xyz"),
        )

        val url = lmsClient.resolveUploadDownloadUrl(20932869L)
        assertEquals("https://media.courses.cuc.edu.cn/download/file/abc?token=xyz", url)
    }

    @Test(expected = UpstreamException.SessionExpired::class)
    fun `lms resolveUploadDownloadUrl throws SessionExpired when redirected to sso`() = runTest {
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/user/index"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>ok</html>"))
        server.enqueue(
            MockResponse().setResponseCode(302)
                .addHeader("Location", "https://sso.cuc.edu.cn/authserver/login"),
        )
        // SessionExpired 后触发一次 ensureLogin(force = true) 重建，仍落地登录页时抛出 SessionExpired
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""<html><title>统一身份认证</title></html>"""),
        )

        lmsClient.resolveUploadDownloadUrl(20932869L)
    }

    @Test
    fun `sessionGuard distinguishes ALIVE, EXPIRED, and NETWORK_ERROR`() = runTest {
        val probeClient = UpstreamHttp.newClient(
            object : CookieJar {
                override fun loadForRequest(url: HttpUrl): List<Cookie> = emptyList()
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
            },
            followRedirects = false,
        )
        val guard = SessionGuard(probeClient, casLoginUrl = server.url("/authserver/login").toString())

        server.enqueue(
            MockResponse().setResponseCode(302)
                .addHeader("Location", "https://bkjw.cuc.edu.cn/dtjwapp/sys/wdkb/*default/index.do?ticket=ST-12345"),
        )
        assertEquals(SessionGuard.ProbeResult.ALIVE, guard.probe())

        server.enqueue(
            MockResponse().setResponseCode(302)
                .addHeader("Location", "https://sso.cuc.edu.cn/authserver/login"),
        )
        assertEquals(SessionGuard.ProbeResult.EXPIRED, guard.probe())

        server.shutdown()
        assertEquals(SessionGuard.ProbeResult.NETWORK_ERROR, guard.probe())
    }
}
