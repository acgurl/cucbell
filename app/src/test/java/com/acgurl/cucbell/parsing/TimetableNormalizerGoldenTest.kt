package com.acgurl.cucbell.parsing

import com.acgurl.cucbell.net.BkjwEnvelope
import com.acgurl.cucbell.net.RawAdjustRow
import com.acgurl.cucbell.net.RawPeriodRow
import com.acgurl.cucbell.net.RawProfileRow
import com.acgurl.cucbell.net.RawScheduleRow
import com.acgurl.cucbell.net.RawTermConfigRow
import com.acgurl.cucbell.net.RawTermRow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * 黄金测试（设计 §5.5 / §11.1）：Kotlin 归一化器吃「本机导出的上游原始响应」，
 * 输出与引擎 CLI `--json` 真实输出逐字段比对。
 *
 * 已知有意差异：引擎 CLI 强制脱敏 teachers/studentId/name（例如 `张**` 形式），
 * App 自用不脱敏——比对时跳过这些字段（设计 §5.5 第 4 条）。
 * 夹具已做二次匿名化处理（真实会话结构、脱敏后学号与姓名）。
 */
class TimetableNormalizerGoldenTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun fixture(name: String): String =
        javaClass.classLoader.getResourceAsStream(name)!!
            .bufferedReader().readText()
            .removePrefix("\uFEFF")

    private inline fun <reified T> decodeRaw(name: String, key: String): List<T> {
        val envelope = json.decodeFromString<BkjwEnvelope<T>>(fixture(name))
        return envelope.datas?.get(key)?.rows.orEmpty()
    }

    // ---- 课表 slots ----

    @Test
    fun `slots match engine golden output`() {
        val mine = decodeRaw<RawScheduleRow>("fixtures/raw/bkjw-cxxszhxqkb.json", "cxxszhxqkb")
            .map(::normalizeScheduleRow)
        val golden = json.decodeFromString<GoldenWeek>(fixture("fixtures/engine/golden-tt-week.json"))

        assertEquals(golden.slots.size, mine.size)

        val mineByKey = mine.associateBy { it.key }
        val goldenByKey = golden.slots.associateBy { it.key }
        assertEquals(goldenByKey.keys, mineByKey.keys)

        goldenByKey.forEach { (key, expected) ->
            val actual = mineByKey[key]
            assertNotNull("缺少 slot：$key", actual)
            // 有意差异：teachers 引擎脱敏，跳过（设计 §5.5）
            assertEquals(expected.copy(teachers = emptyList()), actual!!.copy(teachers = emptyList()))
        }
    }

    // ---- 节次表 periods ----

    @Test
    fun `periods match engine golden output`() {
        val mine = decodeRaw<RawPeriodRow>("fixtures/raw/bkjw-jc.json", "jc")
            .map(::normalizePeriodRow)
            .sortedBy { it.index ?: 0 }
        val golden = json.decodeFromString<GoldenWeek>(fixture("fixtures/engine/golden-tt-week.json"))

        assertEquals(golden.periods, mine)
    }

    // ---- 学期 dqxnxq ----

    @Test
    fun `term matches engine golden output`() {
        val mine = normalizeTermRow(decodeRaw<RawTermRow>("fixtures/raw/bkjw-dqxnxq.json", "dqxnxq").first())
        val golden = json.decodeFromString<GoldenCurrent>(fixture("fixtures/engine/golden-tt-current.json"))
        assertEquals(golden.term, mine)
    }

    // ---- 学期配置 cxxljc（termStart/ZZC/ZJXZC）----

    @Test
    fun `term config matches engine golden output`() {
        val mine = normalizeTermConfig(decodeRaw<RawTermConfigRow>("fixtures/raw/bkjw-cxxljc.json", "cxxljc").firstOrNull())
        val golden = json.decodeFromString<GoldenCurrent>(fixture("fixtures/engine/golden-tt-current.json"))
        assertEquals(golden.termStart, mine.termStart)
        assertEquals(golden.totalWeeks, mine.totalWeeks)
        assertEquals(golden.teachingWeeks, mine.teachingWeeks)
    }

    // ---- 学籍档案（脱敏字段跳过）----

    @Test
    fun `profile matches engine golden output except masked fields`() {
        val mine = normalizeProfileRow(decodeRaw<RawProfileRow>("fixtures/raw/bkjw-cxxsjbxx.json", "cxxsjbxx").firstOrNull())
        val golden = json.decodeFromString<GoldenCurrent>(fixture("fixtures/engine/golden-tt-current.json")).student
        assertNotNull(golden)
        // studentId/name 引擎强制脱敏 → 跳过；院系专业班级不脱敏，必须一致
        assertEquals(golden!!.college, mine.college)
        assertEquals(golden.major, mine.major)
        assertEquals(golden.className, mine.className)
    }

    // ---- 调停补 ----

    @Test
    fun `adjustments match engine golden output`() {
        val mine = decodeRaw<RawAdjustRow>("fixtures/raw/bkjw-xsdkkc.json", "xsdkkc")
            .map(::normalizeAdjustment)
        val golden = json.decodeFromString<GoldenAdjust>(fixture("fixtures/engine/golden-tt-adjust.json"))

        assertEquals(golden.items.size, mine.size)

        val mineByKey = mine.associateBy { it.key }
        val goldenByKey = golden.items.associateBy { it.key }
        assertEquals(goldenByKey.keys, mineByKey.keys)
        goldenByKey.forEach { (key, expected) ->
            val actual = mineByKey[key]
            assertNotNull("缺少调停补记录：$key", actual)
            assertEquals(stripTeachers(expected), stripTeachers(actual!!))
        }
    }

    // ---- 课程聚合 ----

    @Test
    fun `course groups match engine golden output`() {
        val mine = groupCourses(
            decodeRaw<RawScheduleRow>("fixtures/raw/bkjw-cxxszhxqkb.json", "cxxszhxqkb")
                .map(::normalizeScheduleRow),
        )
        val golden = json.decodeFromString<GoldenWeek>(fixture("fixtures/engine/golden-tt-week.json"))
        assertEquals(golden.courses.size, mine.size)
        val mineKeys = mine.map { "${it.courseCode}|${it.sectionNumber}" }.sorted()
        val goldenKeys = golden.courses.map { "${it.courseCode}|${it.sectionNumber}" }.sorted()
        assertEquals(goldenKeys, mineKeys)
    }

    // ---- 单双周展开（fixture 真实位串）----

    @Test
    fun `real fixture week bits expand correctly`() {
        // 壳页真实位串 0000111111111111100（20 位）→ 第 5~17 周（引擎 SKZC 展开语义）
        val weeks = parseWeekBits("0000111111111111100")
        assertEquals(listOf(5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17), weeks)
    }

    private fun stripTeachers(adjustment: Adjustment): Adjustment = adjustment.copy(
        from = adjustment.from.copy(teachers = emptyList()),
        to = adjustment.to.copy(teachers = emptyList()),
    )
}

// ---- 黄金输出包装（引擎 CLI --json 顶层结构）----

@Serializable
private data class GoldenWeek(
    val term: Term? = null,
    val slots: List<Slot> = emptyList(),
    val periods: List<Period> = emptyList(),
    val courses: List<CourseGroup> = emptyList(),
)

@Serializable
private data class GoldenCurrent(
    val term: Term? = null,
    val totalWeeks: Int? = null,
    val teachingWeeks: Int? = null,
    val termStart: String? = null,
    val student: StudentProfile? = null,
)

@Serializable
private data class GoldenAdjust(
    val items: List<Adjustment> = emptyList(),
)
