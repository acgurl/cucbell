package com.acgurl.cucbell.parsing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校园网无感知认证 / 报停 / 认证日志三个只读页面的 DOM 解析。
 */
class InetExtraPagesNormalizerTest {

    @Test
    fun `mac auth parses switch state and bound devices`() {
        val html = """
            <div class="panel">
              <a class="auth-switch" aria-checked="true" data-url="/user/mac-auth/toggle"><span></span></a>
              <table class="table auth-device-table">
                <thead><tr><th>设备名</th><th>MAC</th><th>添加时间</th><th>操作</th></tr></thead>
                <tbody>
                  <tr><td>我的手机</td><td>AA:BB:CC:DD:EE:FF</td><td>2026-10-01</td>
                      <td><a class="unlock-mac" href="#">解锁</a></td></tr>
                  <tr><td>平板</td><td>11:22:33:44:55:66</td><td>—</td>
                      <td><a class="lock-mac" href="#">锁定</a></td></tr>
                  <tr><td>缺列</td><td>00:00:00:00:00:00</td></tr>
                </tbody>
              </table>
            </div>
        """.trimIndent()

        val data = InetNormalizer.parseInetMacAuth(html)
        assertEquals(true, data.enabled)
        assertEquals(2, data.devices.size)
        assertEquals("我的手机", data.devices[0].name)
        assertEquals("AA:BB:CC:DD:EE:FF", data.devices[0].mac)
        assertEquals("2026-10-01", data.devices[0].addedAt)
        assertEquals(true, data.devices[0].locked)
        assertEquals("平板", data.devices[1].name)
        assertNull(data.devices[1].addedAt)
        assertEquals(false, data.devices[1].locked)
    }

    @Test
    fun `mac auth handles missing switch and empty device table`() {
        val noSwitch = InetNormalizer.parseInetMacAuth("<div>无开关</div>")
        assertNull(noSwitch.enabled)
        assertTrue(noSwitch.devices.isEmpty())

        val off = InetNormalizer.parseInetMacAuth("""<a class="auth-switch" aria-checked="false"></a>""")
        assertEquals(false, off.enabled)

        val emptyTable = InetNormalizer.parseInetMacAuth(
            """<table class="auth-device-table"><tbody><tr class="empty"><td>暂无数据</td></tr></tbody></table>""",
        )
        assertTrue(emptyTable.devices.isEmpty())
    }

    @Test
    fun `suspension parses status description and records`() {
        val html = """
            <div class="suspension-status-title">账号正常</div>
            <div class="suspension-status-desc">报停期间不计费</div>
            <table class="suspension-table">
              <thead><tr><th>报停时间</th><th>恢复时间</th><th>时长</th><th>状态</th></tr></thead>
              <tbody>
                <tr><td>2026-01-10</td><td>2026-02-10</td><td>31 天</td><td>已恢复</td></tr>
                <tr><td>2026-07-01</td><td>—</td><td>—</td><td>报停中</td></tr>
              </tbody>
            </table>
        """.trimIndent()

        val data = InetNormalizer.parseInetSuspension(html)
        assertEquals("账号正常", data.status)
        assertEquals("报停期间不计费", data.description)
        assertEquals(2, data.records.size)
        assertEquals("2026-01-10", data.records[0].stoppedAt)
        assertEquals("2026-02-10", data.records[0].resumedAt)
        assertEquals("31 天", data.records[0].duration)
        assertEquals("已恢复", data.records[0].status)
        assertNull(data.records[1].resumedAt)
        assertNull(data.records[1].duration)
        assertEquals("报停中", data.records[1].status)
    }

    @Test
    fun `suspension handles empty state row`() {
        val data = InetNormalizer.parseInetSuspension(
            """
            <div class="suspension-status-title">账号正常</div>
            <table class="suspension-table"><tbody><tr class="suspension-empty"><td>暂无报停记录</td></tr></tbody></table>
            """.trimIndent(),
        )
        assertEquals("账号正常", data.status)
        assertNull(data.description)
        assertTrue(data.records.isEmpty())
    }

    @Test
    fun `auth log parses five columns and pagination`() {
        val html = """
            <div class="summary">共 32 条</div>
            <table class="records-table">
              <thead><tr><th>时间</th><th>IP</th><th>MAC</th><th>结果</th><th>原因</th></tr></thead>
              <tbody>
                <tr><td>2026-12-05 08:00</td><td>10.1.2.3</td><td>AA:BB:CC:DD:EE:FF</td><td>认证成功</td><td>—</td></tr>
                <tr><td>2026-12-04 22:10</td><td>10.1.2.4</td><td>11:22:33:44:55:66</td><td>认证失败</td><td>密码错误</td></tr>
                <tr><td>列不足</td><td>10.1.2.5</td></tr>
              </tbody>
            </table>
            <ul class="pagination">
              <li class="active"><a href="/log/auth?page=2&per-page=15">2</a></li>
              <li><a href="/log/auth?page=3&per-page=15">3</a></li>
            </ul>
        """.trimIndent()

        val page = InetNormalizer.parseInetAuthLog(html, requestedPage = 2, requestedSize = 15)
        assertEquals(2, page.items.size)
        assertEquals("2026-12-05 08:00", page.items[0].time)
        assertEquals("10.1.2.3", page.items[0].ip)
        assertEquals("AA:BB:CC:DD:EE:FF", page.items[0].mac)
        assertEquals("认证成功", page.items[0].result)
        assertNull(page.items[0].reason)
        assertEquals("密码错误", page.items[1].reason)
        assertEquals(32, page.total)
        assertEquals(2, page.page)
        assertEquals(15, page.pageSize)
        assertEquals(3, page.totalPages)
        assertTrue(page.items[0].result.orEmpty().contains("成功"))
        assertFalse(page.items[1].result.orEmpty().contains("成功"))
    }

    @Test
    fun `auth log without table returns empty page`() {
        val page = InetNormalizer.parseInetAuthLog("<div>无表格</div>", requestedPage = 1, requestedSize = 15)
        assertTrue(page.items.isEmpty())
        assertEquals(0, page.total)
        assertEquals(0, page.totalPages)
        assertEquals(1, page.page)
        assertEquals(15, page.pageSize)
    }
}
