package com.acgurl.cucbell.sync

import com.acgurl.cucbell.net.RawLmsTodosResponse
import com.acgurl.cucbell.parsing.TodoItem
import com.acgurl.cucbell.parsing.normalizeTodos
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/**
 * 畅课待办入库与分组测试（设计 §5.2 / §10 R5 / §11.1）。
 */
class TodoIngestorTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun fixture(name: String): String =
        javaClass.classLoader.getResourceAsStream(name)!!
            .bufferedReader().readText()
            .removePrefix("\uFEFF")

    @Test
    fun `ingest real lms fixture converts UTC to epoch and preserves important ids`() {
        val raw = json.decodeFromString<RawLmsTodosResponse>(fixture("fixtures/raw/lms-todos.json"))
        val items = normalizeTodos(raw.todoList)
        val firstId = items.first().id!!

        val entities = TodoIngestor.ingest(
            items = items,
            importantIds = setOf(firstId),
            nowEpoch = 1_700_000_000_000L,
        )

        assertEquals(items.size, entities.size)
        val marked = entities.first { it.id == firstId }
        assertTrue(marked.isImportant)
        assertNotNull(marked.endAtEpoch)
        // 验证 2026-12-06T14:00:00Z = 北京时间 22:00
        val firstWithUtc = entities.first { it.endTimeRaw == "2026-12-06T14:00:00Z" }
        val bj = Instant.ofEpochMilli(firstWithUtc.endAtEpoch!!).atZone(ZoneId.of("Asia/Shanghai"))
        assertEquals(22, bj.hour)
    }

    @Test
    fun `ingest deduplicates by id and skips malformed endTime`() {
        val items = listOf(
            TodoItem(id = 1L, title = "作业A", endTime = "2026-12-06T14:00:00Z"),
            TodoItem(id = 1L, title = "作业A新版", endTime = "2026-12-06T15:00:00Z"),
            TodoItem(id = 2L, title = "坏格式", endTime = "not-a-timestamp"),
            TodoItem(id = 3L, title = "无截止", endTime = null),
        )

        val entities = TodoIngestor.ingest(items)
        assertEquals(2, entities.size)
        assertEquals("作业A新版", entities.first { it.id == 1L }.title)
        assertFalse(entities.any { it.id == 2L })
        assertEquals(null, entities.first { it.id == 3L }.endAtEpoch)
    }

    @Test
    fun `sameContent ignores lastSeenAt and detects real changes`() {
        val items = listOf(TodoItem(id = 1L, title = "作业A", endTime = "2026-12-06T14:00:00Z"))
        val first = TodoIngestor.ingest(items, nowEpoch = 100L)
        val later = TodoIngestor.ingest(items, nowEpoch = 200L)
        assertTrue(TodoIngestor.sameContent(first, later))

        val renamed = TodoIngestor.ingest(
            listOf(TodoItem(id = 1L, title = "作业B", endTime = "2026-12-06T14:00:00Z")),
            nowEpoch = 300L,
        )
        assertFalse(TodoIngestor.sameContent(first, renamed))
        assertFalse(TodoIngestor.sameContent(first, emptyList()))
    }

    @Test
    fun `groupTodos classifies overdue, today, tomorrow, this week, later, and no deadline`() {
        val zone = ZoneId.of("Asia/Shanghai")
        // 2026-12-03T10:00:00+08:00 (Thursday)
        val now = Instant.parse("2026-12-03T02:00:00Z").toEpochMilli()
        val items = listOf(
            TodoItem(id = 1L, title = "已过期", endTime = "2026-12-03T01:00:00Z"),
            TodoItem(id = 2L, title = "今天", endTime = "2026-12-03T14:00:00Z"),
            TodoItem(id = 3L, title = "明天", endTime = "2026-12-04T14:00:00Z"),
            TodoItem(id = 4L, title = "本周日", endTime = "2026-12-06T14:00:00Z"),
            TodoItem(id = 5L, title = "下周", endTime = "2026-12-10T14:00:00Z"),
            TodoItem(id = 6L, title = "无截止", endTime = null),
        )

        val entities = TodoIngestor.ingest(items, nowEpoch = now)
        val grouped = TodoIngestor.groupTodos(entities, nowEpoch = now, zoneId = zone)

        assertEquals(1L, grouped[TodoIngestor.TodoGroup.OVERDUE]?.single()?.id)
        assertEquals(2L, grouped[TodoIngestor.TodoGroup.TODAY]?.single()?.id)
        assertEquals(3L, grouped[TodoIngestor.TodoGroup.TOMORROW]?.single()?.id)
        assertEquals(4L, grouped[TodoIngestor.TodoGroup.THIS_WEEK]?.single()?.id)
        assertEquals(5L, grouped[TodoIngestor.TodoGroup.LATER]?.single()?.id)
        assertEquals(6L, grouped[TodoIngestor.TodoGroup.NO_DEADLINE]?.single()?.id)
    }
}
