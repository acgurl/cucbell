package com.acgurl.cucbell.parsing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 融合门户行政待办卡片归一化测试（对照 cuc-cli `normalizePortalAdminTodo` 与 `extractAdminTodoPayload`）。
 */
class PortalAdminTodoNormalizerTest {

    private fun obj(text: String): JsonObject =
        Json.parseToJsonElement(text.trimIndent()) as JsonObject

    @Test
    fun `normalizes legacy field aliases`() {
        val todo = PortalNormalizer.normalizeAdminTodo(
            obj(
                """
                {
                  "wid": "T1",
                  "taskName": "请假审批",
                  "systemName": "学工系统",
                  "createTime": "2026-11-20",
                  "status": "待审批",
                  "pcUrl": "https://i.cuc.edu.cn/task/1"
                }
                """,
            ),
        )
        assertEquals(
            PortalAdminTodo(
                id = "T1",
                title = "请假审批",
                source = "学工系统",
                time = "2026-11-20",
                status = "待审批",
                url = "https://i.cuc.edu.cn/task/1",
            ),
            todo,
        )
    }

    @Test
    fun `normalizes newer field names and rejects rows without id or title`() {
        val todo = PortalNormalizer.normalizeAdminTodo(
            obj(
                """
                {
                  "id": 42,
                  "title": "评教",
                  "appName": "教务",
                  "startTime": "2026-12-01",
                  "state": "待处理",
                  "url": "/task/42"
                }
                """,
            ),
        )
        assertEquals("42", todo?.id)
        assertEquals("评教", todo?.title)
        assertEquals("教务", todo?.source)
        assertEquals("待处理", todo?.status)
        assertEquals("/task/42", todo?.url)

        assertNull(PortalNormalizer.normalizeAdminTodo(obj("""{"status":"待处理"}""")))
        assertNull(PortalNormalizer.normalizeAdminTodo(null))
    }

    @Test
    fun `extracts array payload`() {
        val items = PortalNormalizer.extractAdminTodos(
            Json.parseToJsonElement(
                """
                [
                  {"id":"A","title":"待办 A"},
                  {"id":"B","taskName":"待办 B"},
                  {"status":"无标题占位"}
                ]
                """.trimIndent(),
            ),
        )
        assertEquals(listOf("A", "B"), items.map { it.id })
    }

    @Test
    fun `extracts container payload variants`() {
        val rows = PortalNormalizer.extractAdminTodos(
            Json.parseToJsonElement(
                """
                {"rows":[{"wid":"R1","taskName":"甲"}],"total":9}
                """.trimIndent(),
            ),
        )
        assertEquals("R1", rows.single().id)

        val list = PortalNormalizer.extractAdminTodos(
            Json.parseToJsonElement(
                """
                {"todos":[{"id":"T1","title":"乙"}]}
                """.trimIndent(),
            ),
        )
        assertEquals("T1", list.single().id)
    }

    @Test
    fun `extracts double encoded json string and single object`() {
        val encoded = "\"[{\\\"id\\\":\\\"S1\\\",\\\"title\\\":\\\"字符串待办\\\"}]\""
        val fromString = PortalNormalizer.extractAdminTodos(Json.parseToJsonElement(encoded))
        assertEquals("S1", fromString.single().id)

        val single = PortalNormalizer.extractAdminTodos(
            Json.parseToJsonElement("""{"id":"ONE","title":"单条"}"""),
        )
        assertEquals("ONE", single.single().id)
    }

    @Test
    fun `merges primary and secondary cards keeping first occurrence`() {
        val primary = listOf(
            PortalAdminTodo(id = "1", title = "主卡"),
            PortalAdminTodo(id = null, title = "无 ID", time = "2026-12-01"),
        )
        val secondary = listOf(
            PortalAdminTodo(id = "1", title = "列表卡重复"),
            PortalAdminTodo(id = null, title = "无 ID", time = "2026-12-01"),
            PortalAdminTodo(id = "2", title = "列表卡新增"),
        )
        val merged = PortalNormalizer.mergeAdminTodos(primary, secondary)
        assertEquals(listOf("主卡", "无 ID", "列表卡新增"), merged.map { it.title })
    }
}