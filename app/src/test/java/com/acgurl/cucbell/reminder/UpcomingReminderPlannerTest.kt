package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.parsing.ExamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 「即将提醒」规划器测试：与真实调度器同口径，覆盖窗口、开关与排序。
 */
class UpcomingReminderPlannerTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")
    private val hourMillis = 3_600_000L
    private val now: Long = epoch("2026-12-08", "07:00")

    private fun epoch(day: String, time: String): Long =
        ZonedDateTime.of(LocalDate.parse(day), LocalTime.parse(time), shanghai)
            .toInstant()
            .toEpochMilli()

    private fun event(id: Long, day: String, start: String, end: String) = ClassEventEntity(
        id = id,
        teachingClassId = "TC-$id",
        xnxqdm = "2026-2027-1",
        courseName = "视听语言",
        displayName = "视听语言",
        date = day,
        startTime = start,
        endTime = end,
        startPeriod = 1,
        endPeriod = 2,
        room = "一教306",
        weekNo = 14,
        weekday = 2,
        isAdjusted = false,
    )

    private fun todo(id: Long, endEpoch: Long) = TodoEntity(
        id = id,
        courseId = 1L,
        courseName = "视听语言",
        courseCode = "C001",
        title = "期末论文",
        type = "homework",
        endTimeRaw = null,
        endAtEpoch = endEpoch,
        isLocked = false,
        lastSeenAt = now,
    )

    private fun exam(id: String, startEpoch: Long) = ExamItem(
        id = id,
        courseName = "高等数学",
        room = "48教201",
        startAtEpoch = startEpoch,
        endAtEpoch = startEpoch + 2 * hourMillis,
    )

    private fun plan(
        events: List<ClassEventEntity> = emptyList(),
        todos: List<TodoEntity> = emptyList(),
        exams: List<ExamItem> = emptyList(),
        courseEnabled: Boolean = true,
        todoOffsets: List<Int> = listOf(24, 1),
        examEnabled: Boolean = true,
    ): List<UpcomingReminder> = UpcomingReminderPlanner.plan(
        nowEpoch = now,
        events = events,
        todos = todos,
        exams = exams,
        courseReminderEnabled = courseEnabled,
        courseLeadMinutes = 10,
        todoOffsetsHours = todoOffsets,
        examRemindersEnabled = examEnabled,
        // 显式固定校区时区：CI runner 是 UTC，课程事件的本地时刻会整体平移，排序断言必须与设备时区无关
        zoneId = shanghai,
    )

    @Test
    fun `lists course leads todo offsets and exam moments sorted by time`() {
        val items = plan(
            events = listOf(
                event(1L, "2026-12-08", "08:00", "09:40"),
                event(2L, "2026-12-10", "14:00", "15:40"),
            ),
            todos = listOf(todo(7L, now + 30 * hourMillis)),
            exams = listOf(exam("e1", now + 48 * hourMillis)),
        )

        // 今天 07:50 课前 → 30h 后截止的 24h / 1h 提醒 → 考试前一天 20:00 → 考前 1 小时 → 12-10 13:50 课前
        assertEquals(
            listOf(
                UpcomingReminderKind.COURSE,
                UpcomingReminderKind.TODO,
                UpcomingReminderKind.TODO,
                UpcomingReminderKind.EXAM,
                UpcomingReminderKind.EXAM,
                UpcomingReminderKind.COURSE,
            ),
            items.map { it.kind },
        )
        assertEquals(listOf(now + 50 * 60_000L, now + 6 * hourMillis), items.take(2).map { it.atEpoch })
        assertEquals(now + 6 * hourMillis + 23 * hourMillis, items[2].atEpoch)
        // 课前提醒只列「课前」那一段，上课中 / 下课的状态切换不算是提醒
        assertTrue(items.filter { it.kind == UpcomingReminderKind.COURSE }.all { it.detail.contains("上课") })
        assertTrue(items.first { it.kind == UpcomingReminderKind.COURSE }.detail.contains("一教306"))
        assertTrue(items.first { it.kind == UpcomingReminderKind.TODO }.detail.contains("提前 24 小时"))
        // 考前一天 20:00：考试在 12-10 07:00
        assertEquals(epoch("2026-12-09", "20:00"), items[3].atEpoch)
    }

    @Test
    fun `course reminders outside the scheduling window are not listed`() {
        val items = plan(events = listOf(event(3L, "2026-12-12", "08:00", "09:40")))

        assertTrue(items.isEmpty())
    }

    @Test
    fun `switches gate each reminder kind`() {
        val events = listOf(event(1L, "2026-12-08", "08:00", "09:40"))
        val todos = listOf(todo(7L, now + 30 * hourMillis))
        val exams = listOf(exam("e1", now + 48 * hourMillis))

        assertTrue(plan(events, todos, exams, courseEnabled = false).none { it.kind == UpcomingReminderKind.COURSE })
        assertTrue(plan(events, todos, exams, todoOffsets = emptyList()).none { it.kind == UpcomingReminderKind.TODO })
        assertTrue(plan(events, todos, exams, examEnabled = false).none { it.kind == UpcomingReminderKind.EXAM })
        assertTrue(plan(events, todos, exams, false, emptyList(), false).isEmpty())
    }

    @Test
    fun `reminders beyond the horizon or whose time already passed are dropped`() {
        // 10 天后截止：提前 24 小时与提前 1 小时都落在 7 天窗口之外
        assertTrue(plan(todos = listOf(todo(9L, now + 240 * hourMillis))).isEmpty())

        // 4 天后截止：两档都在窗口内
        val inside = plan(todos = listOf(todo(11L, now + 100 * hourMillis)))
        assertEquals(listOf(now + 76 * hourMillis, now + 99 * hourMillis), inside.map { it.atEpoch })

        // 30 分钟后截止：两档的提醒点都已经过了，不再补列
        assertTrue(plan(todos = listOf(todo(10L, now + hourMillis / 2))).isEmpty())
    }
}
