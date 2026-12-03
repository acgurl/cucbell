package com.acgurl.cucbell.parsing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class CampusNormalizersTest {

    @Test
    fun `CardNormalizer converts fen to yuan, status, bills, and transactions`() {
        val accountJson = Json.parseToJsonElement(
            """
            {
              "accountinfo": {
                "balance": 12345,
                "accstatus": 1,
                "cardUserinfo": { "username": "测试同学" }
              },
              "cardinfos": [{ "effectdate": "2028-06-30 00:00:00" }],
              "qrcodeinfo": { "effectdate": "2028-06-30" }
            }
            """.trimIndent(),
        ).jsonObject

        val account = CardNormalizer.normalizeAccount(accountJson)
        assertEquals("测试同学", account.holderName)
        assertEquals(123.45, account.balance, 0.001)
        assertEquals("1", account.status.code)
        assertEquals("正常", account.status.label)
        assertEquals("2028-06-30", account.validUntil)
        assertTrue(account.hasPhysicalCard)
        assertTrue(account.hasVirtualCard)

        val months = CardNormalizer.lastMonths(3, YearMonth.of(2026, 12))
        assertEquals(listOf("2026-10", "2026-11", "2026-12"), months)

        val bills = CardNormalizer.normalizeBills(
            Json.parseToJsonElement("[1050, 0, 25000]").jsonArray,
            months,
        )
        assertEquals(3, bills.months.size)
        assertEquals(10.50, bills.months[0].amount, 0.001)
        assertEquals(250.0, bills.months[2].amount, 0.001)

        val txPageJson = Json.parseToJsonElement(
            """
            {
              "total": 25,
              "rows": [
                {
                  "mername": "一食堂",
                  "txname": "POS消费",
                  "txamt": -1550,
                  "balance": 12345,
                  "txdate": "2026-12-03 12:15:30",
                  "txcode": "1001"
                },
                {
                  "mername": "微信充值",
                  "txname": "校园卡充值",
                  "txamt": 10000,
                  "balance": 13895,
                  "txdate": 1700000000000,
                  "txcode": "2001"
                }
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val txPage = CardNormalizer.normalizeTransactionPage(txPageJson, page = 1, pageSize = 20)
        assertEquals(25, txPage.total)
        assertEquals(2, txPage.totalPages)
        assertEquals(84.50, txPage.pageSum, 0.001)
        assertEquals("out", txPage.items[0].direction)
        assertEquals(-15.50, txPage.items[0].amount, 0.001)
        assertEquals("2026-12-03 12:15:30", txPage.items[0].time)
        assertEquals("in", txPage.items[1].direction)
        assertEquals(100.0, txPage.items[1].amount, 0.001)
    }

    @Test
    fun `CardNormalizer aggregates monthly consumption from transactions and keeps legacy cache compatible`() {
        val months = listOf("2026-10", "2026-11", "2026-12")
        val transactions = listOf(
            CardTransaction(merchant = "一食堂", amount = -12.34, time = "2026-10-05 12:00:00"),
            CardTransaction(merchant = "二食堂", amount = -5.66, time = "2026-10-20 18:00:00"),
            CardTransaction(merchant = "退款", amount = 2.00, time = "2026-10-21 09:00:00"),
            CardTransaction(merchant = "退款", amount = 5.00, time = "2026-11-10 08:00:00"),
            CardTransaction(merchant = "历史消费", amount = -99.00, time = "2026-09-30 23:59:59"),
            CardTransaction(merchant = "无时间记录", amount = -10.00, time = null),
        )

        val aggregated = CardNormalizer.aggregateMonthlyConsumption(months, transactions)
        assertEquals(CardBills.SOURCE_TRANSACTIONS, aggregated.source)
        assertEquals(3, aggregated.months.size)
        assertEquals("2026-10", aggregated.months[0].month)
        assertEquals(16.00, aggregated.months[0].amount, 0.001)
        assertEquals(3, aggregated.months[0].count)

        assertEquals("2026-11", aggregated.months[1].month)
        assertEquals(0.0, aggregated.months[1].amount, 0.001)
        assertEquals(0L, java.lang.Double.doubleToRawLongBits(aggregated.months[1].amount))
        assertEquals(1, aggregated.months[1].count)

        assertEquals("2026-12", aggregated.months[2].month)
        assertEquals(0.0, aggregated.months[2].amount, 0.001)
        assertEquals(0, aggregated.months[2].count)
        assertFalse(aggregated.needsTransactionFallback())

        val legacyJson = """{"currency":"CNY","months":[{"month":"2026-11","amount":0.0},{"month":"2026-12","amount":0.0}]}"""
        val legacyBills = Json.decodeFromString<CardBills>(legacyJson)
        assertEquals(CardBills.SOURCE_BILLS, legacyBills.source)
        assertNull(legacyBills.months[0].count)
        assertTrue(legacyBills.needsTransactionFallback())
    }

    @Test
    fun `CardNormalizer classifies trade types, filters by date and type, and excludes non-consumption from monthly totals`() {
        val consumption = CardTransaction(merchant = "一食堂", title = "POS消费", amount = -12.0, time = "2026-12-01 12:00:00", timestamp = 100L)
        val refund = CardTransaction(merchant = "一食堂", title = "POS冲正退款", amount = 2.0, time = "2026-12-01 12:05:00", timestamp = 200L)
        val recharge = CardTransaction(merchant = "微信", title = "银行转账充值", amount = 100.0, time = "2026-12-02 08:00:00", timestamp = 300L)
        val subsidy = CardTransaction(merchant = "学校资助", title = "餐补发放", amount = 50.0, time = "2026-11-15 09:00:00", timestamp = 50L)
        val transfer = CardTransaction(merchant = "电费转账", title = "转出", amount = -30.0, time = "2026-11-20 10:00:00", timestamp = 60L)
        val fallbackOut = CardTransaction(merchant = "未知商户", title = null, amount = -3.5, time = "2026-12-03 07:00:00", timestamp = 400L)
        val fallbackIn = CardTransaction(merchant = "未知入账", title = null, amount = 20.0, time = "2026-12-03 06:00:00", timestamp = 350L)

        assertEquals(CardTradeType.CONSUMPTION, CardNormalizer.classifyTradeType(consumption))
        assertEquals(CardTradeType.CONSUMPTION, CardNormalizer.classifyTradeType(refund))
        assertEquals(CardTradeType.RECHARGE, CardNormalizer.classifyTradeType(recharge))
        assertEquals(CardTradeType.SUBSIDY, CardNormalizer.classifyTradeType(subsidy))
        assertEquals(CardTradeType.TRANSFER, CardNormalizer.classifyTradeType(transfer))
        assertEquals(CardTradeType.CONSUMPTION, CardNormalizer.classifyTradeType(fallbackOut))
        assertEquals(CardTradeType.RECHARGE, CardNormalizer.classifyTradeType(fallbackIn))

        val mixed = listOf(consumption, refund, recharge, subsidy, transfer, fallbackOut, fallbackIn)
        val sorted = CardNormalizer.sortTransactionsNewestFirst(mixed)
        assertEquals(fallbackOut, sorted.first())
        assertEquals(subsidy, sorted.last())

        val decemberConsumption = CardNormalizer.filterTransactions(
            transactions = sorted,
            from = "2026-12-01",
            to = "2026-12-31",
            type = CardTradeType.CONSUMPTION,
        )
        assertEquals(listOf(fallbackOut, refund, consumption), decemberConsumption)

        val novemberTransfers = CardNormalizer.filterTransactions(
            transactions = sorted,
            from = "2026-11-01",
            to = "2026-11-30",
            type = CardTradeType.TRANSFER,
        )
        assertEquals(listOf(transfer), novemberTransfers)

        val bills = CardNormalizer.aggregateMonthlyConsumption(listOf("2026-11", "2026-12"), sorted)
        assertEquals(0.0, bills.months[0].amount, 0.001)
        assertEquals(0, bills.months[0].count)
        assertEquals(13.50, bills.months[1].amount, 0.001)
        assertEquals(3, bills.months[1].count)
    }

    @Test
    fun `InetNormalizer parses home, expandable product packages, center, detail log, and pay log`() {
        assertEquals(1024L * 1024 * 1024 * 50, InetNormalizer.parseTrafficBytes("50 GB"))
        assertEquals(512L * 1024 * 1024, InetNormalizer.parseTrafficBytes("512MB"))
        assertEquals(0.0, InetNormalizer.parseAmountYuan("免费")!!, 0.001)
        assertEquals(30.5, InetNormalizer.parseAmountYuan("¥ 30.50")!!, 0.001)

        val homeHtml = """
            <div class="query-user">
              <ul>
                <li class="list-group-item"><label>学工号：</label>202600000001</li>
                <li class="list-group-item"><label>姓名：</label>测试学生</li>
                <li class="list-group-item"><label>账户状态：</label>正常</li>
                <li class="list-group-item"><label>总可用流量：</label>48.50 GB</li>
                <li class="list-group-item"><label>无感知认证：</label>已开启</li>
                <li class="list-group-item"><label>在线设备数量：</label>2</li>
              </ul>
            </div>
            <div class="query-online">
              <table class="home-device-table">
                <tbody>
                  <tr data-key="sess-1">
                    <td>10.10.1.2</td><td>2026-12-03 08:00:00</td><td>1.25 GB</td>
                    <td>校园网基础包</td><td>AA:BB:CC:DD:EE:FF</td><td>我的手机</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div id="w5-container">
              <table>
                <tbody>
                  <tr>
                    <td>1</td><td>学生基础产品</td><td>按流量计费</td><td>12.00 GB</td><td>2026-12-31</td>
                  </tr>
                  <tr class="kv-expand-detail-row">
                    <td colspan="5">
                      <table>
                        <tbody>
                          <tr data-key="pkg-9">
                            <td>月度免费流量</td><td>48.50 GB</td><td>2026-12-31</td><td>免费</td><td>总流量：60.00 GB 80.8%</td>
                          </tr>
                        </tbody>
                      </table>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div class="home-billing-explanation"><p>每月赠送 60GB</p></div>
        """.trimIndent()

        val home = InetNormalizer.parseInetHome(homeHtml)
        assertEquals("202600000001", home.account.studentId)
        assertEquals("48.50 GB", home.account.availableTraffic)
        assertEquals(true, home.account.macAuthEnabled)
        assertEquals(2, home.account.onlineCount)
        assertEquals(1, home.onlineDevices.size)
        assertEquals("sess-1", home.onlineDevices[0].sessionId)
        assertEquals("我的手机", home.onlineDevices[0].remark)
        assertEquals(1, home.products.size)
        assertEquals(1, home.products[0].packages.size)
        assertEquals("月度免费流量", home.products[0].packages[0].name)
        assertEquals(80.8, home.products[0].packages[0].percent!!, 0.01)
        assertEquals("每月赠送 60GB", home.billingExplanation)

        val detailHtml = """
            <div class="summary">共 35 条记录</div>
            <table class="records-table">
              <tbody>
                <tr>
                  <td>202600000001</td><td>2026-12-03 08:00</td><td>2026-12-03 10:00</td>
                  <td>AA:BB:CC:DD:EE:01</td><td>Android</td><td>10.1.1.1</td><td>::</td>
                  <td>学生基础产品</td><td>512 MB</td><td>2小时</td>
                </tr>
              </tbody>
            </table>
            <ul class="pagination"><li class="active"><a href="?page=1&per-page=15">1</a></li><li><a href="?page=3">3</a></li></ul>
        """.trimIndent()
        val detailPage = InetNormalizer.parseInetDetailLog(detailHtml, requestedPage = 1, requestedSize = 15)
        assertEquals(35, detailPage.total)
        assertEquals(3, detailPage.totalPages)
        assertNull(detailPage.items[0].ipv6)
        assertEquals("Android", detailPage.items[0].os)
        assertEquals(512L * 1024 * 1024, detailPage.items[0].usedTrafficBytes)
    }

    @Test
    fun `PortalNormalizer parses notice columns, list items, detail html and attachments`() {
        val colJson = Json.parseToJsonElement(
            """{"LMDM":"01","LMMC":"教务通知","LMMC_YW":"Academic","ZTMS":"选课与考试","PX":1}""",
        ).jsonObject
        val col = PortalNormalizer.normalizeNoticeColumn(colJson)
        assertEquals("01", col.id)
        assertEquals("教务通知", col.name)
        assertEquals(1, col.order)

        val itemJson = Json.parseToJsonElement(
            """
            {
              "GGDM": 10086,
              "GGBT": "关于期末考试安排的通知",
              "GGZY": "请各位同学按时参加考试",
              "LMDM": "01",
              "LMDM_DISPLAY": "教务通知",
              "FBBM": "教务处",
              "FBRXM": "教务老师",
              "FBSJ": "2026-12-03 09:00",
              "SFYD": "0",
              "SFZD": "1",
              "FJ": "f1,f2",
              "FILE_NAME": "考场表.xlsx,须知.pdf"
            }
            """.trimIndent(),
        ).jsonObject
        val item = PortalNormalizer.normalizeNoticeItem(itemJson)
        assertEquals("10086", item.id)
        assertFalse(item.read)
        assertTrue(item.pinned)
        assertEquals(2, item.attachments.size)
        assertEquals("考场表.xlsx", item.attachments[0].name)

        val detailJson = Json.parseToJsonElement(
            """
            {
              "GG_DATA": {
                "GGDM": "10086",
                "GGBT": "关于期末考试安排的通知",
                "FBBM_DISPLAY": "本科生院",
                "FBSJ": "2026-12-03 09:00",
                "TXFS_DISPLAY": "门户,企业微信",
                "YDS": 420,
                "GGNR": "<p>第一段说明&amp;注意事项</p><p>第二段内容<br/>换行文本</p>"
              },
              "FJ_LIST": [
                { "WID": "w1", "FILE_NAME": "日程表.pdf", "URL": "/attach/1.pdf" }
              ]
            }
            """.trimIndent(),
        ).jsonObject
        val detail = PortalNormalizer.normalizeNoticeDetail(detailJson)
        assertEquals("本科生院", detail.department)
        assertEquals(420, detail.readCount)
        assertEquals(listOf("门户", "企业微信"), detail.channels)
        assertEquals("第一段说明&注意事项\n第二段内容\n换行文本", detail.content)
        assertEquals(1, detail.attachments.size)
        assertEquals("/attach/1.pdf", detail.attachments[0].url)
    }
}
