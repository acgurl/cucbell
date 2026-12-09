package com.acgurl.cucbell.reminder

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.BellApplication
import com.acgurl.cucbell.MainActivity
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.settings.AppSettings
import com.acgurl.cucbell.data.settings.SettingsRepository
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.MessageClient
import com.acgurl.cucbell.net.OpacClient
import com.acgurl.cucbell.parsing.CardNormalizer
import com.acgurl.cucbell.parsing.OpacBorrowItem
import com.acgurl.cucbell.reminder.workers.CampusReminderWorker
import com.acgurl.cucbell.sync.AcademicRepository
import com.acgurl.cucbell.sync.CampusRepository
import com.acgurl.cucbell.sync.SyncCoordinator
import com.acgurl.cucbell.sync.refreshOverviewIfStale
import com.acgurl.cucbell.util.AppLog
import com.acgurl.cucbell.util.catchingNonCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * 校园提醒调度器：把「已接好的只读数据」变成本地提醒。
 *
 * 设计红线：
 * - 只发系统通知 / WorkManager 单次任务，绝不写系统时钟闹钟；
 * - 只使用已缓存或只读接口数据，不做任何上游写操作；
 * - 首次运行只建立基线，不把历史公告/未读消息全部弹一遍。
 */
class CampusReminderScheduler(
    context: Context,
    private val settingsRepository: SettingsRepository,
    private val campusRepository: CampusRepository,
    private val academicRepository: AcademicRepository,
    private val messageClient: MessageClient,
    private val opacClient: OpacClient,
    private val cookieStore: CookieStore,
    private val persistence: ReminderPersistence,
) {

    private val appContext = context.applicationContext
    private val workManager = WorkManager.getInstance(appContext)
    private val mutex = Mutex()

    /** 后台心跳入口：刷新校园概览、消息、考试与借阅，并按需排提醒。 */
    suspend fun refreshAndNotify() = mutex.withLock {
        val settings = settingsRepository.current()
        if (!settings.notificationsEnabled) return@withLock
        val now = System.currentTimeMillis()
        val state = persistence.load()
        if (now - state.lastCampusCheckAt < HEARTBEAT_THROTTLE_MILLIS) return@withLock

        withContext(Dispatchers.IO) {
            catchingNonCancellation { campusRepository.refreshOverviewIfStale() }

            if (settings.campusNoticesEnabled) {
                evaluateNotices(settings, now)
                evaluateMessages(settings, now)
            }
            if (settings.cardLowBalanceEnabled) evaluateCard(settings, now)
            if (settings.inetTrafficAlertEnabled) evaluateInet(settings, now)
            if (settings.examRemindersEnabled) scheduleExamReminders(now)
            if (settings.libraryDueRemindersEnabled) scheduleLibraryReminders(now)

            persistence.update { it.copy(lastCampusCheckAt = now) }
        }
    }

    /** 课表同步结果处理：由后台 SyncWorker 调用，避免前台重复打扰。 */
    suspend fun handleSyncReport(report: SyncCoordinator.SyncReport) {
        if (!report.timetableChanged && !report.termSwitched) return
        val settings = settingsRepository.current()
        if (!settings.notificationsEnabled || !settings.timetableChangeEnabled) return
        val now = System.currentTimeMillis()
        val at = if (settings.quietHoursEnabled && settings.isQuietNow(now)) {
            nextMorning(now, settings.quietHoursEnd)
        } else {
            now
        }
        val title = if (report.termSwitched) {
            "新学期课表已同步"
        } else {
            "课表有更新"
        }
        val body = if (report.termSwitched) {
            "请打开课表检查新课程；早八闹钟仍需你手动创建"
        } else {
            "调课、停课或补课可能已变化，请打开课表确认"
        }
        scheduleTimetableUpdate(at, title, body)
    }

    suspend fun cancelAll() {
        workManager.cancelAllWorkByTag(TAG_EXAM)
        workManager.cancelAllWorkByTag(TAG_LIBRARY)
        workManager.cancelAllWorkByTag(TAG_TIMETABLE)
    }

    fun cancelExamReminders() {
        workManager.cancelAllWorkByTag(TAG_EXAM)
    }

    fun cancelLibraryReminders() {
        workManager.cancelAllWorkByTag(TAG_LIBRARY)
    }

    // ---- 校园公告 ----

    private suspend fun evaluateNotices(settings: AppSettings, now: Long) {
        val snapshot = campusRepository.snapshot.value
        val notices = snapshot.latestNotices
        if (notices.isEmpty()) return
        val ids = notices.mapNotNull { it.id?.takeIf(String::isNotBlank) }
        if (ids.isEmpty()) return
        val state = persistence.load()
        if (!state.noticeInitialized) {
            persistence.update {
                it.copy(noticeInitialized = true, seenNoticeIds = ids.takeLast(MAX_SEEN_NOTICES))
            }
            return
        }
        val seen = state.seenNoticeIds.toSet()
        val newIds = ids.filterNot(seen::contains)
        if (newIds.isEmpty()) return
        if (settings.quietHoursEnabled && settings.isQuietNow(now)) return
        val newest = notices.firstOrNull { it.id in newIds }
        val count = newIds.size
        val title = if (count == 1) "校园公告有 1 条新内容" else "校园公告有 $count 条新内容"
        val body = newest?.title?.takeIf { it.isNotBlank() } ?: "点击查看校园公告"
        postNow(title, body, BellApplication.CHANNEL_CAMPUS, MainActivity.TAB_CAMPUS_NOTICES)
        persistence.update { current ->
            current.copy(
                seenNoticeIds = (current.seenNoticeIds + newIds)
                    .distinct()
                    .takeLast(MAX_SEEN_NOTICES),
                lastNoticeNotifyAt = now,
            )
        }
    }

    // ---- 消息中心 ----

    private suspend fun evaluateMessages(settings: AppSettings, now: Long) {
        val apps = catchingNonCancellation { messageClient.apps() }.getOrNull() ?: return
        val total = apps.sumOf { it.unexpiredUnread ?: it.unread ?: 0 }
        val state = persistence.load()
        if (!state.messageInitialized) {
            persistence.update { it.copy(messageInitialized = true, lastMessageUnreadTotal = total) }
            return
        }
        if (total <= state.lastMessageUnreadTotal) {
            if (total < state.lastMessageUnreadTotal) {
                persistence.update { it.copy(lastMessageUnreadTotal = total) }
            }
            return
        }
        if (settings.quietHoursEnabled && settings.isQuietNow(now)) return
        val unreadApps = apps.filter { (it.unexpiredUnread ?: it.unread ?: 0) > 0 }
            .mapNotNull { it.name?.takeIf(String::isNotBlank) }
            .take(3)
        val title = "消息中心有 $total 条未读"
        val body = if (unreadApps.isEmpty()) {
            "点击查看学校推送的消息"
        } else {
            unreadApps.joinToString("、") + " 等有新消息"
        }
        postNow(title, body, BellApplication.CHANNEL_CAMPUS, MainActivity.TAB_CAMPUS_MESSAGES)
        persistence.update { it.copy(lastMessageUnreadTotal = total) }
    }

    // ---- 校园卡 ----

    private suspend fun evaluateCard(settings: AppSettings, now: Long) {
        val account = campusRepository.snapshot.value.cardAccount ?: return
        if (account.balance >= settings.cardLowBalanceYuan) return
        val state = persistence.load()
        if (now - state.lastLowBalanceNotifyAt < LOW_BALANCE_COOLDOWN_MILLIS) return
        if (settings.quietHoursEnabled && settings.isQuietNow(now)) return
        postNow(
            title = "校园卡余额偏低",
            body = "当前余额 ¥${CardNormalizer.formatYuan(account.balance)}，低于你设置的 ${settings.cardLowBalanceYuan} 元，建议及时充值",
            channel = BellApplication.CHANNEL_CAMPUS,
            tab = MainActivity.TAB_CAMPUS_CARD,
        )
        persistence.update { it.copy(lastLowBalanceNotifyAt = now) }
    }

    // ---- 校园网流量 ----

    private suspend fun evaluateInet(settings: AppSettings, now: Long) {
        val home = campusRepository.snapshot.value.inetHome ?: return
        val remaining = home.account.availableTrafficBytes ?: return
        val total = home.products
            .flatMap { it.packages }
            .sumOf { it.totalTrafficBytes ?: 0L }
        if (total <= 0L || remaining < 0L) return
        val percent = remaining * 100.0 / total
        if (percent > settings.inetTrafficAlertPercent) return
        val state = persistence.load()
        if (now - state.lastTrafficNotifyAt < TRAFFIC_COOLDOWN_MILLIS) return
        if (settings.quietHoursEnabled && settings.isQuietNow(now)) return
        val display = home.account.availableTraffic?.takeIf { it.isNotBlank() }
            ?: "${percent.toInt()}%"
        postNow(
            title = "校园网流量不足",
            body = "剩余流量 $display（约 ${percent.toInt()}%，已低于你设置的 ${settings.inetTrafficAlertPercent}%），请留意套餐余量",
            channel = BellApplication.CHANNEL_CAMPUS,
            tab = MainActivity.TAB_CAMPUS_NET,
        )
        persistence.update { it.copy(lastTrafficNotifyAt = now) }
    }

    // ---- 考试提醒 ----

    private suspend fun scheduleExamReminders(now: Long) {
        val snapshot = catchingNonCancellation { academicRepository.refreshExamsIfStale() }.getOrNull()
            ?: academicRepository.snapshot.value.examSnapshot
            ?: return
        workManager.cancelAllWorkByTag(TAG_EXAM)
        val posted = persistence.load().postedReminderKeys.toSet()
        snapshot.exams.forEach { exam ->
            CampusReminderPlanner.examMoments(exam, now).forEach { moment ->
                if (moment.key !in posted) {
                    enqueueOneTime(
                        kind = CampusReminderWorker.KIND_EXAM,
                        moment = moment,
                        tag = TAG_EXAM,
                    )
                }
            }
        }
    }

    // ---- 借阅到期提醒 ----

    private suspend fun scheduleLibraryReminders(now: Long) {
        if (!cookieStore.hasSsoToken()) return
        val items = fetchBorrowItems()
        if (items.isEmpty()) return
        workManager.cancelAllWorkByTag(TAG_LIBRARY)
        val posted = persistence.load().postedReminderKeys.toSet()
        val zone = ZoneId.of("Asia/Shanghai")
        items.forEach { item ->
            val due = CampusReminderPlanner.parseDueDate(item.dueDate) ?: return@forEach
            val itemKey = item.recCtrlId ?: item.barcode ?: item.title
            CampusReminderPlanner.borrowMoments(itemKey, item.title, due, now, zone).forEach { moment ->
                if (moment.key !in posted) {
                    enqueueOneTime(
                        kind = CampusReminderWorker.KIND_LIBRARY,
                        moment = moment,
                        tag = TAG_LIBRARY,
                    )
                }
            }
        }
    }

    private suspend fun fetchBorrowItems(): List<OpacBorrowItem> {
        val first = catchingNonCancellation { opacClient.borrowInfo(pageNo = 1, pageSize = 20) }
            .onFailure { AppLog.i("CampusReminder", "借阅提醒拉取失败：${it.message}") }
            .getOrNull() ?: return emptyList()
        val extraPages = (2..first.totalPages.coerceAtMost(3)).mapNotNull { page ->
            catchingNonCancellation { opacClient.borrowInfo(pageNo = page, pageSize = 20) }.getOrNull()
        }
        return (listOf(first) + extraPages).flatMap { it.items }
    }

    // ---- 通用投递 ----

    private fun enqueueOneTime(
        kind: String,
        moment: CampusReminderPlanner.ReminderMoment,
        tag: String,
    ) {
        val delay = moment.atEpochMillis - System.currentTimeMillis()
        if (delay <= 0L) return
        val data = Data.Builder()
            .putString(CampusReminderWorker.KEY_KIND, kind)
            .putString(CampusReminderWorker.KEY_TITLE, moment.title)
            .putString(CampusReminderWorker.KEY_BODY, moment.body)
            .putString(CampusReminderWorker.KEY_DEDUP, moment.key)
            .putLong(ReminderDeliveryLog.PLANNED_AT_KEY, moment.atEpochMillis)
            .build()
        val request = OneTimeWorkRequestBuilder<CampusReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(data)
            .addTag(tag)
            .build()
        workManager.enqueueUniqueWork(moment.key, ExistingWorkPolicy.KEEP, request)
    }

    private fun scheduleTimetableUpdate(atEpochMillis: Long, title: String, body: String) {
        val delay = (atEpochMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val data = Data.Builder()
            .putString(CampusReminderWorker.KEY_KIND, CampusReminderWorker.KIND_TIMETABLE)
            .putString(CampusReminderWorker.KEY_TITLE, title)
            .putString(CampusReminderWorker.KEY_BODY, body)
            .putLong(ReminderDeliveryLog.PLANNED_AT_KEY, atEpochMillis)
            .build()
        val request = OneTimeWorkRequestBuilder<CampusReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(data)
            .addTag(TAG_TIMETABLE)
            .build()
        workManager.enqueueUniqueWork(WORK_TIMETABLE, ExistingWorkPolicy.REPLACE, request)
    }

    private fun postNow(title: String, body: String, channel: String, tab: String) {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val id = ("$title|$body").hashCode() and 0x7fffffff
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_NAV_TAB, tab)
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(appContext, channel)
            .setSmallIcon(R.drawable.ic_status_off)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        runCatching { NotificationManagerCompat.from(appContext).notify(id, notification) }
            .onFailure { AppLog.w("CampusReminder", "发送校园提醒失败", it) }
    }

    /** 免打扰时段按用户设置判定（设置页可调，默认 22:00–08:00）。 */
    private fun AppSettings.isQuietNow(now: Long): Boolean =
        CampusReminderPlanner.isQuietHour(now, quietHoursStart, quietHoursEnd)

    private fun nextMorning(now: Long, endHour: Int): Long {
        val zone = ZoneId.of("Asia/Shanghai")
        val current = Instant.ofEpochMilli(now).atZone(zone)
        // 还没到当天结束点就顺延到今天的结束点，否则是明天的结束点
        val date = current.toLocalDate().plusDays(if (current.hour < endHour) 0 else 1)
        return LocalDateTime.of(date, LocalTime.of(endHour.coerceIn(0, 23), 0))
            .atZone(zone).toInstant().toEpochMilli()
    }

    companion object {
        private const val HEARTBEAT_THROTTLE_MILLIS = 30L * 60_000L
        private const val LOW_BALANCE_COOLDOWN_MILLIS = 3L * 24 * 60 * 60_000L
        private const val TRAFFIC_COOLDOWN_MILLIS = 7L * 24 * 60 * 60_000L
        private const val MAX_SEEN_NOTICES = 200
        private const val TAG_EXAM = "reminder_exam"
        private const val TAG_LIBRARY = "reminder_library"
        private const val TAG_TIMETABLE = "reminder_timetable"
        private const val WORK_TIMETABLE = "reminder_timetable_update"
    }
}