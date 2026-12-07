package com.acgurl.cucbell.net

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpacClientTest {

    private class MemoryPersistence : CookieStore.Persistence {
        var saved: String? = null
        override suspend fun load(): String? = saved
        override suspend fun save(json: String) {
            saved = json
        }
    }

    private lateinit var server: MockWebServer
    private lateinit var client: OpacClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val cookieStore = CookieStore(MemoryPersistence())
        val origin = server.url("").toString().trimEnd('/')
        client = OpacClient(
            client = UpstreamHttp.newClient(cookieStore, followRedirects = true),
            cookieStore = cookieStore,
            origin = origin,
        )
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun `search posts form and parses envelope`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "result": {"code": 0, "msg": "success"},
                  "pageNo": 1,
                  "totalPage": 2,
                  "total": 12,
                  "data": [
                    {
                      "recCtrlId": "01h0000001",
                      "title": "传播学概论",
                      "authors": "郭庆光",
                      "publisher": "中国人民大学出版社",
                      "pubdateDate": "2011",
                      "bookSearchNo": "G206/G1",
                      "guancangCount": 5,
                      "kejieCount": 2
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )

        val result = client.search("传播学", "TEXTALL", pageNo = 1, pageSize = 10)
        assertEquals(2, result.totalPages)
        assertEquals(12, result.total)
        assertEquals("传播学概论", result.items.single().title)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/search-full-result.json", request.path)
        val body = request.body.readUtf8()
        assertTrue(body.contains("keyword="))
        assertTrue(body.contains("solrType=TEXTALL"))
        assertTrue(body.contains("pageNo=1"))
        assertTrue(body.contains("pageSize=10"))
    }

    @Test
    fun `search detects waf challenge page`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html;charset=UTF-8")
                .setBody("""<html><div class="lds-roller"></div><p>真人检测中...自动检测请求</p></html>"""),
        )

        val error = runCatching { client.search("传播学") }.exceptionOrNull()
        assertTrue(error is UpstreamException.OpacVerificationRequired)
    }

    @Test
    fun `detail parses html with holdings`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html;charset=UTF-8")
                .setBody(
                    """
                    <html><h3>理解媒介</h3>
                    <p>ISBN/ISSN：<span class="space">9787100000000</span></p>
                    <tbody id="guancanglist">
                      <tr><td>A</td><td>流通库</td><td>1600001</td><td>G206/M1</td><td>1600001</td><td></td><td>在架可借</td></tr>
                    </tbody></html>
                    """.trimIndent(),
                ),
        )

        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "application/json;charset=UTF-8")
                .setBody(
                    """
                    {"result":{"code":0},"data":[
                      {"operateDate":"2025","bcount":2},
                      {"operateDate":"2026","bcount":9}
                    ]}
                    """.trimIndent(),
                ),
        )

        val detail = client.detail("01h0000001", "理解媒介")
        assertEquals("理解媒介", detail.title)
        assertEquals(1, detail.availableCount)
        assertEquals(listOf("2026", "2025"), detail.borrowTrend.map { it.year })
        assertEquals(listOf(9, 2), detail.borrowTrend.map { it.count })

        val detailRequest = server.takeRequest()
        assertEquals("/bookInfo_01h0000001.html", detailRequest.path)
        val trendRequest = server.takeRequest()
        assertEquals("/bookBorrow.json?bookid=01h0000001", trendRequest.path)
    }

    @Test
    fun `detail survives borrow trend failure`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html;charset=UTF-8")
                .setBody("""<html><h3>理解媒介</h3></html>"""),
        )
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"result":{"code":-1}}"""))

        val detail = client.detail("01h0000001", "理解媒介")
        assertEquals("理解媒介", detail.title)
        assertTrue(detail.borrowTrend.isEmpty())

        assertEquals("/bookInfo_01h0000001.html", server.takeRequest().path)
        assertEquals("/bookBorrow.json?bookid=01h0000001", server.takeRequest().path)
    }

    @Test
    fun `borrow performs reader login then parses page`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html;charset=UTF-8")
                .setBody("<html><title>借书信息</title>reader</html>"),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "application/json;charset=UTF-8")
                .setBody(
                    """{"result":{"code":0,"msg":"success"},"pageNo":1,"totalPage":1,"total":0,"data":[]}""",
                ),
        )

        val page = client.borrowInfo()
        assertEquals(0, page.total)
        assertTrue(page.items.isEmpty())

        val loginRequest = server.takeRequest()
        assertEquals("/caslogin.html", loginRequest.path)
        val borrowRequest = server.takeRequest()
        assertEquals("/reader-borrowinfo.json", borrowRequest.path)
        assertEquals("POST", borrowRequest.method)
    }

    @Test
    fun `borrow login waf triggers verification`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html;charset=UTF-8")
                .setBody("""<html><p>真人检测中...自动检测请求</p></html>"""),
        )

        val error = runCatching { client.borrowInfo() }.exceptionOrNull()
        assertTrue(error is UpstreamException.OpacVerificationRequired)
    }
}