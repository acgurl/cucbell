package com.acgurl.cucbell.reminder

import com.acgurl.cucbell.util.AppLog
import kotlinx.serialization.Serializable

/**
 * 一次提醒任务的实际投递样本：只记种类与「计划 / 实际」两个时刻，不记提醒正文。
 *
 * 课前实况、待办、考试与借阅提醒都走 WorkManager 延时任务，没有精确闹钟权限，
 * 到点时刻可能被系统省电策略推迟。留下样本才能回答「提醒到底迟了没有」。
 */
@Serializable
data class ReminderDelivery(
    val kind: String,
    val plannedAt: Long,
    val firedAt: Long,
) {
    val latenessMillis: Long get() = (firedAt - plannedAt).coerceAtLeast(0L)
}

/** 延迟统计摘要：样本数、中位数、最大值（秒）与迟到条数。 */
data class ReminderLatencySummary(
    val count: Int,
    val medianSeconds: Long,
    val maxSeconds: Long,
    val delayedCount: Int,
)

/**
 * 投递样本的纯函数部分：种类常量、有界留存与统计。
 */
object ReminderDeliveryLog {

    const val KIND_COURSE = "course"
    const val KIND_TODO = "todo"
    const val KIND_EXAM = "exam"
    const val KIND_LIBRARY = "library"
    const val KIND_TIMETABLE = "timetable"

    /** WorkManager 输入键：任务计划触发时刻（epoch 毫秒）。各调度器写入、各 Worker 读取。 */
    const val PLANNED_AT_KEY = "planned_at"

    /** 最多保留的样本数：够看近几天的趋势，又不会把 DataStore 撑大。 */
    const val MAX_RECORDS = 40

    /** 迟到超过 2 分钟记为一次「迟到」：课前提醒默认提前 10 分钟，再晚就失去意义。 */
    const val DELAYED_THRESHOLD_MILLIS = 2L * 60_000L

    fun record(
        existing: List<ReminderDelivery>,
        delivery: ReminderDelivery,
    ): List<ReminderDelivery> = (existing + delivery).takeLast(MAX_RECORDS)

    fun summarize(records: List<ReminderDelivery>): ReminderLatencySummary? {
        if (records.isEmpty()) return null
        val sorted = records.map { it.latenessMillis }.sorted()
        val middle = sorted.size / 2
        val median = if (sorted.size % 2 == 1) {
            sorted[middle]
        } else {
            (sorted[middle - 1] + sorted[middle]) / 2
        }
        return ReminderLatencySummary(
            count = sorted.size,
            medianSeconds = median / 1_000L,
            maxSeconds = sorted.last() / 1_000L,
            delayedCount = sorted.count { it > DELAYED_THRESHOLD_MILLIS },
        )
    }
}

/**
 * Worker 到点时调用：把本次计划 / 实际时刻写入本地样本。
 * 旧版本排下的任务没有计划时刻；持久化失败也不该影响提醒投递，所以两种情况都静默跳过。
 */
suspend fun ReminderPersistence.recordDelivery(kind: String, plannedAt: Long) {
    if (plannedAt <= 0L) return
    runCatching {
        update { state ->
            state.copy(
                reminderDeliveries = ReminderDeliveryLog.record(
                    existing = state.reminderDeliveries,
                    delivery = ReminderDelivery(
                        kind = kind,
                        plannedAt = plannedAt,
                        firedAt = System.currentTimeMillis(),
                    ),
                ),
            )
        }
    }.onFailure { AppLog.w("ReminderDelivery", "记录提醒投递样本失败", it) }
}
