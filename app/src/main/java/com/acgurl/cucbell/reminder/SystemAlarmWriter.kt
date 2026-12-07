package com.acgurl.cucbell.reminder

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.Settings
import com.acgurl.cucbell.util.AppLog
import java.util.Calendar

/**
 * 闹钟写入/清理抽象（便于单元测试注入假实现）。
 */
interface AlarmWriter {
    fun isSystemClockAvailable(): Boolean
    fun canWriteInBackground(): Boolean
    fun writeAlarm(plan: AlarmPlan, activityContext: Context? = null): Boolean
    fun dismissAlarm(label: String, activityContext: Context? = null): Boolean
    fun openSystemAlarms(activityContext: Context): Boolean
    fun dismissAllCucAlarms(activityContext: Context? = null): Boolean
}

/**
 * 系统闹钟写入器（设计 §6.3 / §6.4 / §10）。
 * - 优先使用系统时钟 `ACTION_SET_ALARM` + `EXTRA_SKIP_UI=true`；
 * - 无系统时钟处理者时降级为 `AlarmManager.setAndAllowWhileIdle` + 通知提醒（§10）。
 */
class SystemAlarmWriter(context: Context) : AlarmWriter {

    private val appContext = context.applicationContext

    override fun isSystemClockAvailable(): Boolean {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
        return appContext.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null
    }

    override fun canWriteInBackground(): Boolean = Settings.canDrawOverlays(appContext)

    override fun writeAlarm(plan: AlarmPlan, activityContext: Context?): Boolean {
        if (!isSystemClockAvailable()) {
            return scheduleFallbackAlarm(plan)
        }
        val launcher = activityContext ?: appContext
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, plan.hour)
            putExtra(AlarmClock.EXTRA_MINUTES, plan.minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, plan.label)
            putExtra(AlarmClock.EXTRA_VIBRATE, true)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            if (plan.type == AlarmPlanType.WEEKLY_EARLY_EIGHT && plan.weekday != null) {
                putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, arrayListOf(toCalendarDay(plan.weekday)))
            }
            if (launcher !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return runCatching {
            launcher.startActivity(intent)
            AppLog.i("AlarmWriter", "写入系统闹钟：${plan.label} (${plan.hour}:${"%02d".format(plan.minute)})")
            true
        }.getOrElse { error ->
            AppLog.w("AlarmWriter", "系统闹钟写入被拦截或失败：${plan.label}", error)
            false
        }
    }

    override fun dismissAlarm(label: String, activityContext: Context?): Boolean {
        if (!isSystemClockAvailable()) {
            cancelFallbackAlarm(label)
            return true
        }
        val launcher = activityContext ?: appContext
        val dismissIntent = Intent(AlarmClock.ACTION_DISMISS_ALARM).apply {
            putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_LABEL)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            if (launcher !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        if (appContext.packageManager.resolveActivity(dismissIntent, PackageManager.MATCH_DEFAULT_ONLY) == null) {
            AppLog.w("AlarmWriter", "设备不支持 ACTION_DISMISS_ALARM：$label")
            return false
        }
        return runCatching {
            launcher.startActivity(dismissIntent)
            AppLog.i("AlarmWriter", "已请求系统时钟解除闹钟：$label")
            true
        }.getOrElse { error ->
            AppLog.w("AlarmWriter", "解除系统闹钟失败：$label", error)
            false
        }
    }

    override fun openSystemAlarms(activityContext: Context): Boolean {
        val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
            if (activityContext !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            activityContext.startActivity(intent)
            true
        }.getOrElse { error ->
            AppLog.w("AlarmWriter", "无法打开系统闹钟列表", error)
            false
        }
    }

    override fun dismissAllCucAlarms(activityContext: Context?): Boolean =
        dismissAlarm(AlarmLabelFormatter.PREFIX, activityContext)

    private fun scheduleFallbackAlarm(plan: AlarmPlan): Boolean {
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return false
        val triggerAt = plan.triggerEpochMillis()
        if (triggerAt <= System.currentTimeMillis()) return false
        val pendingIntent = buildFallbackPendingIntent(plan.label, fallbackRequestCode(plan.label))
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        AppLog.w("AlarmWriter", "无系统时钟 App，已降级注册 inexact 闹钟通知：${plan.label}")
        return true
    }

    private fun cancelFallbackAlarm(label: String) {
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        val pendingIntent = buildFallbackPendingIntent(label, fallbackRequestCode(label))
        alarmManager.cancel(pendingIntent)
    }

    /**
     * 降级闹钟的 PendingIntent 身份由 (requestCode, Intent filter) 决定，Intent 只有组件、
     * 不带 action/data，所以 requestCode 必须与写入时完全一致，否则 cancel 会落空并留下孤儿闹钟。
     * 写入与取消统一以 label 取 requestCode；label 内含日期与课程，已足够区分窗口内各条早八闹钟。
     */
    private fun fallbackRequestCode(label: String): Int = label.hashCode()

    private fun buildFallbackPendingIntent(label: String, requestCode: Int): PendingIntent {
        val intent = Intent(appContext, FallbackAlarmReceiver::class.java).apply {
            putExtra(FallbackAlarmReceiver.EXTRA_LABEL, label)
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        /** ISO weekday (1=Mon..7=Sun) → java.util.Calendar.DAY_OF_WEEK. */
        fun toCalendarDay(isoWeekday: Int): Int = when (isoWeekday) {
            7 -> Calendar.SUNDAY
            else -> (isoWeekday + 1).coerceIn(Calendar.SUNDAY, Calendar.SATURDAY)
        }
    }
}
