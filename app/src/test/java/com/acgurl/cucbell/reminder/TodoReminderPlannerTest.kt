package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.data.db.TodoEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 待办分级提醒档位计算测试（设计 §6.6 / §11.1）。
 */
class TodoReminderPlannerTest {

    @Test
    fun `skips already-passed offsets and expired todos`() {
        val now = 1_700_000_000_000L
        val hourMs = 3_600_000L
        val todos = listOf(
            // 还有 10 小时截止 -> 24h 档已过，仅保留 1h 档（delay=9h）
            TodoEntity(id = 1L, courseName = "高数", title = "作业1", endAtEpoch = now + 10L * hourMs, lastSeenAt = now),
            // 还有 30 分钟截止 -> 24h 和 1h 档均已过
            TodoEntity(id = 2L, courseName = "线代", title = "作业2", endAtEpoch = now + 1_800_000L, lastSeenAt = now),
            // 已过期
            TodoEntity(id = 3L, courseName = "物理", title = "作业3", endAtEpoch = now - hourMs, lastSeenAt = now),
            // 无截止时间
            TodoEntity(id = 4L, courseName = "英语", title = "作业4", endAtEpoch = null, lastSeenAt = now),
        )

        val plans = TodoReminderPlanner.plan(todos, offsetsHours = listOf(24, 1), nowEpoch = now)
        assertEquals(1, plans.size)
        assertEquals(1L, plans.first().todoId)
        assertEquals(1, plans.first().offsetHours)
        assertEquals(9L * hourMs, plans.first().delayMillis)
    }
}
