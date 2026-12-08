package com.acgurl.cucbell.widget

import com.acgurl.cucbell.data.db.ClassEventEntity
import java.time.LocalTime

/**
 * 桌面小组件的课程聚焦计算（纯函数，可 JVM 单测）。
 *
 * 规则（与小组件展示一致）：
 * 1. 今日有正在上的课 -> 当前课程；
 * 2. 今日还有下一节 -> 下一节；
 * 3. 今日已结束/无课，且明日有课 -> 明日第一节（isTomorrow = true）；
 * 4. 都没有 -> 无聚焦课程。
 */
object WidgetCourseState {

    /** 一次小组件展示所需的课程聚焦结果。 */
    data class Focus(
        val event: ClassEventEntity?,
        val isCurrent: Boolean,
        val isTomorrow: Boolean,
    )

    /** "HH:mm" 解析为当日分钟数；格式非法返回 null。 */
    fun minutesOf(time: String?): Int? {
        if (time == null) return null
        return runCatching {
            val parsed = LocalTime.parse(time)
            parsed.hour * 60 + parsed.minute
        }.getOrNull()
    }

    /** 判断课程在给定时刻是否正在上（含开始、不含结束）。 */
    fun isOngoing(event: ClassEventEntity, nowMinutes: Int): Boolean {
        val start = minutesOf(event.startTime) ?: return false
        val end = minutesOf(event.endTime) ?: return false
        return nowMinutes >= start && nowMinutes < end
    }

    /** 今日聚焦：优先正在上的课，其次下一节；今日已无课返回 null。 */
    fun todayFocus(events: List<ClassEventEntity>, nowMinutes: Int): ClassEventEntity? {
        val ordered = events
            .filter { minutesOf(it.startTime) != null }
            .sortedBy { minutesOf(it.startTime) ?: Int.MAX_VALUE }
        val current = ordered.firstOrNull { isOngoing(it, nowMinutes) }
        if (current != null) return current
        return ordered.firstOrNull { (minutesOf(it.startTime) ?: Int.MAX_VALUE) > nowMinutes }
    }

    /** 取最早开始的课程；时间非法的条目忽略。 */
    fun firstOf(events: List<ClassEventEntity>): ClassEventEntity? =
        events
            .filter { minutesOf(it.startTime) != null }
            .minByOrNull { minutesOf(it.startTime) ?: Int.MAX_VALUE }

    /** 组合今日与明日课程，得到小组件最终聚焦。 */
    fun resolve(
        today: List<ClassEventEntity>,
        tomorrow: List<ClassEventEntity>,
        nowMinutes: Int,
    ): Focus {
        val focus = todayFocus(today, nowMinutes)
        if (focus != null) {
            return Focus(focus, isCurrent = isOngoing(focus, nowMinutes), isTomorrow = false)
        }
        val tomorrowFirst = firstOf(tomorrow)
        return Focus(
            event = tomorrowFirst,
            isCurrent = false,
            isTomorrow = tomorrowFirst != null,
        )
    }
}