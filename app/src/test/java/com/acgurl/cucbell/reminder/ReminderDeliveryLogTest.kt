package com.acgurl.cucbell.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 提醒投递样本测试：有界留存与延迟统计。
 */
class ReminderDeliveryLogTest {

    private val minuteMillis = 60_000L

    private fun sample(kind: String, plannedAt: Long, firedAt: Long) =
        ReminderDelivery(kind = kind, plannedAt = plannedAt, firedAt = firedAt)

    @Test
    fun `record keeps only the most recent samples in order`() {
        var records = emptyList<ReminderDelivery>()
        val total = ReminderDeliveryLog.MAX_RECORDS + 5
        repeat(total) { index ->
            records = ReminderDeliveryLog.record(
                records,
                sample("course", index.toLong(), index + 1L),
            )
        }

        assertEquals(ReminderDeliveryLog.MAX_RECORDS, records.size)
        assertEquals(5L, records.first().plannedAt)
        assertEquals((total - 1).toLong(), records.last().plannedAt)
    }

    @Test
    fun `empty samples have no summary`() {
        assertNull(ReminderDeliveryLog.summarize(emptyList()))
    }

    @Test
    fun `summary reports median max and delayed count`() {
        val summary = ReminderDeliveryLog.summarize(
            listOf(
                sample("course", 0L, 10_000L),
                sample("todo", 0L, 3 * minuteMillis),
                sample("exam", 0L, 40 * minuteMillis),
                sample("todo", 5 * minuteMillis, 4 * minuteMillis),
            ),
        )

        assertEquals(4, summary?.count)
        // 迟到时长排序后为 0s / 10s / 180s / 2400s，偶数个样本取中间两个的平均
        assertEquals(95L, summary?.medianSeconds)
        assertEquals(2400L, summary?.maxSeconds)
        assertEquals(2, summary?.delayedCount)
    }

    @Test
    fun `odd sample count takes the middle value`() {
        val summary = ReminderDeliveryLog.summarize(
            listOf(
                sample("course", 0L, 5_000L),
                sample("course", 0L, 30_000L),
                sample("course", 0L, 50_000L),
            ),
        )

        assertEquals(30L, summary?.medianSeconds)
        assertEquals(0, summary?.delayedCount)
    }

    @Test
    fun `firing earlier than planned never counts as negative lateness`() {
        val early = sample("course", plannedAt = 10_000L, firedAt = 4_000L)

        assertEquals(0L, early.latenessMillis)
        assertEquals(0L, ReminderDeliveryLog.summarize(listOf(early))?.maxSeconds)
    }
}
