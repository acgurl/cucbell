package com.acgurl.cucbell.parsing

import com.acgurl.cucbell.net.RawLmsActivity
import com.acgurl.cucbell.net.RawLmsExam
import com.acgurl.cucbell.net.RawLmsTodosResponse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 畅课待办黄金测试（设计 §5.2/§5.5）：原始 /api/todos 响应 → Kotlin 归一化
 * 与引擎 CLI `cuc lms todo --json` 输出逐字段比对。
 * endTime 保持 UTC ISO 字符串（消费端 Instant.parse → 本地时区，设计 §5.2 关键契约）。
 */
class LmsNormalizerGoldenTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun fixture(name: String): String =
        javaClass.classLoader.getResourceAsStream(name)!!
            .bufferedReader().readText()
            .removePrefix("\uFEFF")

    @Test
    fun `todos match engine golden output`() {
        val raw = json.decodeFromString<RawLmsTodosResponse>(fixture("fixtures/raw/lms-todos.json"))
        val mine = normalizeTodos(raw.todoList)
        val golden = json.decodeFromString<GoldenTodos>(fixture("fixtures/engine/golden-lms-todo.json"))

        assertEquals(golden.items.size, mine.size)
        assertEquals(golden.items, mine)
    }

    @Test
    fun `endTime stays ISO-8601 UTC string`() {
        val raw = json.decodeFromString<RawLmsTodosResponse>(fixture("fixtures/raw/lms-todos.json"))
        val mine = normalizeTodos(raw.todoList)
        // 引擎实测契约：endTime 形如 2026-12-06T14:00:00Z，必须能被 Instant.parse 消费
        mine.filter { it.endTime != null }.forEach { todo ->
            val parsed = runCatching { java.time.Instant.parse(todo.endTime) }
            assertEquals("endTime 非法：${todo.endTime}", true, parsed.isSuccess)
        }
    }

    @Test
    fun `htmlToPlainText converts paragraphs, lists, breaks, and entities`() {
        val html = """
            <p>第一段&nbsp;内容<br/>换行</p>
            <ol><li><strong>课堂展示</strong>：脱稿</li><li>短视频 &#x2764; &#65;</li></ol>
            <script>alert(1)</script>
        """.trimIndent()
        val expected = "第一段 内容\n换行\n\n• 课堂展示 ：脱稿\n• 短视频 ❤ A"
        assertEquals(expected, htmlToPlainText(html))
    }

    @Test
    fun `normalizeActivityDetail handles string and numeric score_percentage and uploads`() {
        val stringScoreJson = """
            {
              "id": 1262580,
              "title": "小组实践作业",
              "type": "homework",
              "start_time": "2026-11-26T10:30:00Z",
              "end_time": "2026-12-20T15:59:00Z",
              "is_closed": false,
              "score_percentage": "30.00",
              "completion_criterion": "提交作业",
              "submit_by_group": true,
              "user_submit_count": 1,
              "submit_times": 3,
              "uploads": [
                {"id": 20809161, "name": "说明.docx", "size": 60831, "type": "document", "allow_download": true},
                {"id": null, "name": "无效附件"}
              ],
              "data": {
                "description": "<p>请提交作品</p>"
              }
            }
        """.trimIndent()
        val raw1 = json.decodeFromString<RawLmsActivity>(stringScoreJson)
        val detail1 = normalizeActivityDetail(raw1, fallbackId = 1262580L)
        assertEquals(1262580L, detail1.id)
        assertEquals(30.0, detail1.scorePercentage!!, 0.001)
        assertEquals("请提交作品", detail1.description)
        assertEquals(true, detail1.submitByGroup)
        assertEquals(1, detail1.userSubmitCount)
        assertEquals(3, detail1.submitTimes)
        assertEquals(1, detail1.uploads.size)
        assertEquals("说明.docx", detail1.uploads.first().name)

        val numericScoreJson = """
            {
              "id": 1252506,
              "title": "作业2",
              "type": "homework",
              "score_percentage": 2.5,
              "deadline": "2026-12-12T15:59:00Z",
              "data": {"description": ""}
            }
        """.trimIndent()
        val raw2 = json.decodeFromString<RawLmsActivity>(numericScoreJson)
        val detail2 = normalizeActivityDetail(raw2, fallbackId = 1252506L)
        assertEquals(2.5, detail2.scorePercentage!!, 0.001)
        assertEquals("", detail2.description)
        assertEquals("2026-12-12T15:59:00Z", detail2.endTime)
    }

    @Test
    fun `normalizeExamDetail and formatters work as expected`() {
        val rawExam = RawLmsExam(
            id = 55L,
            title = "期末机考",
            type = null,
            startTime = "2026-12-20T01:00:00Z",
            endTime = "2026-12-20T03:00:00Z",
            isClosed = false,
            description = "<p>闭卷考试</p>",
        )
        val detail = normalizeExamDetail(rawExam, fallbackId = 55L)
        assertEquals("exam", detail.type)
        assertEquals("闭卷考试", detail.description)

        assertEquals("作业", todoTypeLabel("homework"))
        assertEquals("考试", todoTypeLabel("exam"))
        assertEquals("待办", todoTypeLabel(null))

        assertNull(formatFileSize(null))
        assertEquals("512 B", formatFileSize(512))
        assertEquals("59 KB", formatFileSize(60831))
        assertEquals("1.5 MB", formatFileSize((1.5 * 1024 * 1024).toLong()))

        assertNull(formatScorePercentage(0.0))
        assertEquals("30%", formatScorePercentage(30.0))
        assertEquals("2.5%", formatScorePercentage(2.5))
    }
}

@Serializable
private data class GoldenTodos(
    val items: List<TodoItem> = emptyList(),
)
