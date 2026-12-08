package com.acgurl.cucbell.parsing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpacNormalizerTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun `search envelope parses book summary and pagination`() {
        val root = json.parseToJsonElement(
            """
            {
              "result": {"code": 0, "msg": "success"},
              "pageNo": 2,
              "totalPage": 679,
              "total": 3394,
              "data": [
                {
                  "recCtrlId": "01h0447867",
                  "title": "从 (跨) 文化传播到全球传播",
                  "authors": "贾文山",
                  "isn": "9787519494001",
                  "publisher": "光明日报出版社",
                  "pubdateDate": "2026",
                  "bookSearchNo": "G206-53/JWS",
                  "guancangCount": 2,
                  "kejieCount": 1
                },
                {
                  "recCtrlId": "01h0447572",
                  "title": "",
                  "guancangCount": 2,
                  "kejieCount": 0
                }
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val result = OpacNormalizer.parseSearch(root, "传播学", "TEXTALL", 1)
        assertEquals(2, result.page)
        assertEquals(679, result.totalPages)
        assertEquals(3394, result.total)
        assertEquals(1, result.items.size)
        val book = result.items.single()
        assertEquals("01h0447867", book.recCtrlId)
        assertEquals("贾文山", book.authors)
        assertEquals("G206-53/JWS", book.callNumber)
        assertEquals(2, book.holdingCount)
        assertEquals(1, book.availableCount)
        assertTrue(book.available)
    }

    @Test
    fun `book detail parses metadata counts and holdings`() {
        val html = """
            <html><head><title>书目详情</title></head><body>
            <h3>从 (跨) 文化传播到全球传播</h3>
            <img/>借阅：<span>12</span>人</span>
            <img/>收藏：<span>3</span>人</span>
            <p>ISBN/ISSN：<span class="space">978-7-5194-9400-1</span></p>
            <p>价格：<span class="space">CNY99.00</span></p>
            <p>出版：<span class="space">北京 :光明日报出版社 ,2026</span></p>
            <p>简介：<span class="space">本书以贾文山教授作为主要作者……</span></p>
            <p>责任者：<span class="space">贾文山, (1961-) 编著</span></p>
            <table><thead><tr><td>分馆名</td></tr></thead>
            <tbody id="guancanglist">
              <tr>
                <td>A</td><td>流通库</td><td>1605713</td><td>G206-53/JWS</td>
                <td>1605713</td><td></td><td>在架可借</td>
              </tr>
              <tr>
                <td>A</td><td>阅览室</td><td>1605712</td><td>G206-53/JWS</td>
                <td>1605712</td><td></td><td>在库阅览</td>
              </tr>
            </tbody></table>
            </body></html>
        """.trimIndent()

        val detail = OpacNormalizer.parseDetail("01h0447867", html)
        assertEquals("从 (跨) 文化传播到全球传播", detail.title)
        assertEquals(12, detail.borrowCount)
        assertEquals(3, detail.collectCount)
        assertEquals("本书以贾文山教授作为主要作者……", detail.summary)
        assertTrue(detail.metadata.any { it.label == "责任者" && it.value.contains("贾文山") })
        assertFalse(detail.metadata.any { it.label == "简介" })
        assertEquals(2, detail.holdings.size)
        assertEquals(1, detail.availableCount)
        assertEquals("流通库", detail.holdings[0].department)
        assertEquals("1605713", detail.holdings[0].barcode)
        assertTrue(detail.holdings[0].available)
        assertFalse(detail.holdings[1].available)
    }

    @Test
    fun `borrow envelope parses due date and overdue flag`() {
        val root = json.parseToJsonElement(
            """
            {
              "result": {"code": 0, "msg": "success"},
              "pageNo": 1,
              "totalPage": 1,
              "total": 1,
              "data": [
                {
                  "recCtrlId": "01h0000001",
                  "title": "理解媒介",
                  "isn": "9787100000000",
                  "bookBarcode": "1600001",
                  "bookSearchNo": "G206/M1",
                  "depName": "流通库",
                  "statusDesc": "在借",
                  "mydate": "2026-12-20",
                  "guoqi": 0
                }
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val page = OpacNormalizer.parseBorrowPage(root, 1)
        assertEquals(1, page.total)
        val item = page.items.single()
        assertEquals("理解媒介", item.title)
        assertEquals("2026-12-20", item.dueDate)
        assertFalse(item.overdue)

        val overdueRoot = json.parseToJsonElement(
            """{"data":[{"title":"过期书","mydate":"2026-11-01","guoqi":3}]}""",
        ).jsonObject
        assertTrue(OpacNormalizer.parseBorrowPage(overdueRoot, 1).items.single().overdue)
    }

    @Test
    fun `borrow trend parses year counts sorts desc and drops invalid rows`() {
        val root = json.parseToJsonElement(
            """
            {
              "result": {"code": 0},
              "data": [
                {"operateDate": "2024", "bcount": 3},
                {"operateDate": "2026", "bcount": 12},
                {"operateDate": "2025", "bcount": "7"},
                {"bcount": 9},
                {"operateDate": "2026", "bcount": 1}
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val trend = OpacNormalizer.parseBorrowTrend(root)
        assertEquals(listOf("2026", "2025", "2024"), trend.map { it.year })
        assertEquals(listOf(12, 7, 3), trend.map { it.count })
    }

    @Test
    fun `waf page detection and html cleanup`() {
        val waf = """<html><title>🐴</title><div class="lds-roller"></div><p>真人检测中...自动检测请求，请耐心等待5秒完成检测</p></html>"""
        assertTrue(OpacNormalizer.isWafHtml(waf))
        assertFalse(OpacNormalizer.isWafHtml("""{"result":{"code":0},"data":[]}"""))
        assertEquals("A & B < C", OpacNormalizer.cleanHtml("A &amp; B &lt; C"))
        assertEquals("中传", OpacNormalizer.cleanHtml("&#x4e2d;&#20256;"))
    }

    @Test
    fun `borrow items sort overdue first then nearest due date`() {
        val items = listOf(
            OpacBorrowItem(title = "无日期"),
            OpacBorrowItem(title = "晚到期", dueDate = "2026-12-20"),
            OpacBorrowItem(title = "早到期", dueDate = "2026/12/10"),
            OpacBorrowItem(title = "已逾期", dueDate = "2026-12-01", overdue = true),
        )
        val sorted = OpacNormalizer.sortBorrowItems(items)
        assertEquals(
            listOf("已逾期", "早到期", "晚到期", "无日期"),
            sorted.map { it.title },
        )
    }
}