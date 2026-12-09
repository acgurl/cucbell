package com.acgurl.cucbell.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.MainActivity
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.util.Dates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/**
 * 轻传桌面小组件：今日课程 + 下一节 + 待办计数。
 *
 * 不引入 Glance，直接用 RemoteViews，避免额外依赖与 Compose 运行时冲突；
 * 数据来自 Room 缓存，不需要网络；每 30 分钟由系统刷新，同步完成后也会主动刷新。
 */
class CucBellWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                updateWidgets(context.applicationContext, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun refreshAll(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(ComponentName(appContext, CucBellWidgetProvider::class.java))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.IO).launch {
                updateWidgets(appContext, manager, ids)
            }
        }

        private suspend fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            ids: IntArray,
        ) {
            if (ids.isEmpty()) return
            AppGraph.initialize(context)
            val today = LocalDate.now()
            val now = LocalTime.now()
            val nowMinutes = now.hour * 60 + now.minute
            val nowEpoch = System.currentTimeMillis()
            val tomorrow = today.plusDays(1)
            val events = AppGraph.database.classEventDao()
                .getInDateRange(Dates.format(today), Dates.format(today))
            val tomorrowEvents = AppGraph.database.classEventDao()
                .getInDateRange(Dates.format(tomorrow), Dates.format(tomorrow))
            val semester = AppGraph.database.semesterDao().getCurrent()
            val todos = AppGraph.database.todoDao().getAll()
            val activeTodos = todos.count { it.endAtEpoch == null || it.endAtEpoch > nowEpoch }
            val overdueTodos = todos.count { it.endAtEpoch != null && it.endAtEpoch <= nowEpoch }

            val focus = WidgetCourseState.resolve(events, tomorrowEvents, nowMinutes)
            // 考试周没有课：退回最近一场考试，而不是一直停在「好好休息」
            val nextExam = if (focus.event == null) {
                runCatching {
                    AppGraph.academicRepository.ensureLoaded()
                    WidgetCourseState.nearestExam(
                        AppGraph.academicRepository.snapshot.value.examSnapshot?.exams.orEmpty(),
                        nowEpoch,
                    )
                }.getOrNull()
            } else {
                null
            }
            val focusLabel = when {
                nextExam != null -> context.getString(R.string.widget_exam)
                focus.event == null -> if (events.isNotEmpty()) {
                    context.getString(R.string.widget_day_done)
                } else {
                    context.getString(R.string.widget_no_class)
                }
                focus.isCurrent -> context.getString(R.string.widget_ongoing)
                focus.isTomorrow -> context.getString(R.string.widget_tomorrow)
                else -> context.getString(R.string.widget_next)
            }
            val classText = focus.event?.displayName ?: nextExam?.courseName ?: focusLabel
            val metaText = focus.event?.let { event ->
                val start = event.startTime.take(5)
                val end = event.endTime.take(5)
                val room = event.room?.takeIf { it.isNotBlank() }
                if (room != null) "$start–$end · $room" else "$start–$end"
            } ?: nextExam?.let { exam ->
                val start = exam.startAtEpoch ?: return@let null
                listOfNotNull(Dates.formatLocalDateTime(start), exam.room?.takeIf { it.isNotBlank() })
                    .joinToString(" · ")
            } ?: context.getString(R.string.widget_rest)

            val displayDate = if (focus.isTomorrow) tomorrow else today
            val displayWeek = semester?.termStart?.let { raw ->
                Dates.parse(raw)?.let { Dates.weekNumberOf(displayDate, it) }
            }?.takeIf { it > 0 }
            val weekday = context.resources.getStringArray(R.array.weekday_cn_full)
                .getOrNull(displayDate.dayOfWeek.value - 1).orEmpty()
            val weekText = buildString {
                append("${displayDate.monthValue}月${displayDate.dayOfMonth}日 $weekday")
                if (displayWeek != null) append(" · 第${displayWeek}周")
            }
            val todoText = if (overdueTodos > 0) {
                context.getString(R.string.widget_todo_summary_overdue, activeTodos, overdueTodos)
            } else {
                context.getString(R.string.widget_todo_summary, activeTodos)
            }

            ids.forEach { id ->
                val views = RemoteViews(context.packageName, R.layout.widget_today).apply {
                    setTextViewText(R.id.widget_week, weekText)
                    setTextViewText(R.id.widget_focus_label, focusLabel)
                    setTextViewText(R.id.widget_class, classText)
                    setTextViewText(R.id.widget_meta, metaText)
                    setTextViewText(R.id.widget_todos, todoText)
                    setOnClickPendingIntent(R.id.widget_root, openTimetable(context))
                    setOnClickPendingIntent(R.id.widget_todos, openTodos(context))
                }
                manager.updateAppWidget(id, views)
            }
        }

        private fun openTimetable(context: Context): PendingIntent =
            PendingIntent.getActivity(
                context,
                REQUEST_TIMETABLE,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MainActivity.EXTRA_NAV_TAB, MainActivity.TAB_TIMETABLE)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        private fun openTodos(context: Context): PendingIntent =
            PendingIntent.getActivity(
                context,
                REQUEST_TODOS,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MainActivity.EXTRA_NAV_TAB, MainActivity.TAB_TODOS)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        private const val REQUEST_TIMETABLE = 6101
        private const val REQUEST_TODOS = 6102
    }
}