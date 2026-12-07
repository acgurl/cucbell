package com.acgurl.cucbell.sync

import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.parsing.TodoItem
import com.acgurl.cucbell.util.AppLog
import com.acgurl.cucbell.util.Dates
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 畅课待办入库与分组（纯函数、可 JVM 单测，设计 §5.2 / §8.1 / §10 R5 / §11.1）。
 */
object TodoIngestor {

    enum class TodoGroup(val title: String) {
        OVERDUE("已过期"),
        TODAY("今天"),
        TOMORROW("明天"),
        THIS_WEEK("本周"),
        LATER("更晚"),
        NO_DEADLINE("无截止时间"),
    }

    fun ingest(
        items: List<TodoItem>,
        importantIds: Set<Long> = emptySet(),
        nowEpoch: Long = System.currentTimeMillis(),
    ): List<TodoEntity> {
        val deduped = LinkedHashMap<Long, TodoEntity>()
        for (item in items) {
            val id = item.id ?: continue
            val title = item.title?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val rawEndTime = item.endTime?.trim()?.takeIf { it.isNotEmpty() }
            val endEpoch = if (rawEndTime != null) {
                val parsed = Dates.parseUtcInstant(rawEndTime)
                if (parsed == null) {
                    // 设计 §10：待办 end_time 格式异常 -> 跳过该条 + w 日志，不阻塞其余数据
                    AppLog.w("TodoIngestor", "跳过 end_time 无法解析的待办 id=$id raw=$rawEndTime")
                    continue
                }
                parsed.toEpochMilli()
            } else {
                null
            }
            deduped[id] = TodoEntity(
                id = id,
                courseId = item.courseId,
                courseName = item.courseName?.trim()?.takeIf { it.isNotEmpty() },
                courseCode = item.courseCode?.trim()?.takeIf { it.isNotEmpty() },
                title = title,
                type = item.type?.trim()?.takeIf { it.isNotEmpty() },
                endTimeRaw = rawEndTime,
                endAtEpoch = endEpoch,
                isLocked = item.isLocked,
                isImportant = id in importantIds,
                lastSeenAt = nowEpoch,
            )
        }
        return deduped.values.sortedWith(
            compareBy<TodoEntity> { it.endAtEpoch == null }
                .thenBy { it.endAtEpoch ?: Long.MAX_VALUE }
                .thenBy { it.id },
        )
    }

    /**
     * 判断本地缓存与本次归一化结果的内容是否一致（忽略 [TodoEntity.lastSeenAt] 时间戳）。
     * 一致时跳过全表删/插，避免每次同步都触发 Room 失效与提醒重排。
     */
    fun sameContent(existing: List<TodoEntity>, incoming: List<TodoEntity>): Boolean {
        if (existing.size != incoming.size) return false
        val byId = existing.associateBy { it.id }
        return incoming.all { next ->
            val prev = byId[next.id] ?: return@all false
            prev.copy(lastSeenAt = next.lastSeenAt) == next
        }
    }

    fun groupTodos(
        todos: List<TodoEntity>,
        nowEpoch: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Map<TodoGroup, List<TodoEntity>> {
        val today = Instant.ofEpochMilli(nowEpoch).atZone(zoneId).toLocalDate()
        val tomorrow = today.plusDays(1)
        val endOfWeek = today.plusDays((7 - today.dayOfWeek.value).toLong())

        val grouped = LinkedHashMap<TodoGroup, MutableList<TodoEntity>>()
        for (group in TodoGroup.entries) {
            grouped[group] = mutableListOf()
        }

        for (todo in todos) {
            val endEpoch = todo.endAtEpoch
            val group = when {
                endEpoch == null -> TodoGroup.NO_DEADLINE
                endEpoch <= nowEpoch -> TodoGroup.OVERDUE
                else -> {
                    val dueDate: LocalDate = Instant.ofEpochMilli(endEpoch).atZone(zoneId).toLocalDate()
                    when {
                        !dueDate.isAfter(today) -> TodoGroup.TODAY
                        dueDate == tomorrow -> TodoGroup.TOMORROW
                        !dueDate.isAfter(endOfWeek) -> TodoGroup.THIS_WEEK
                        else -> TodoGroup.LATER
                    }
                }
            }
            grouped.getValue(group).add(todo)
        }
        return grouped.filterValues { it.isNotEmpty() }
    }
}
