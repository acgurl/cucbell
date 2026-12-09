package com.acgurl.cucbell.reminder

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.acgurl.cucbell.util.AppLog

/**
 * 后台运行相关的系统页面跳转与状态读取。
 *
 * 不申请 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`：只把用户带到系统或厂商自己的设置页，
 * 是否放开限制由用户亲手决定。厂商页面的类名随系统版本变化，所以按候选逐个尝试，
 * 全部打不开时退回应用详情页。
 */
object BackgroundAccess {

    /** 一条候选入口：目标包名 + Activity 类名（纯数据，便于 JVM 单测）。 */
    data class Candidate(val packageName: String, val className: String)

    fun isBatteryUnrestricted(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return runCatching {
            powerManager.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(true)
    }

    fun batterySettingsIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", context.packageName, null))

    fun notificationSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    /**
     * 厂商「自启动 / 后台高耗电」管理页候选。匹配 [Build.MANUFACTURER] 或 [Build.BRAND]（不区分大小写）；
     * 没有匹配到或都不认识时返回空列表，由调用方退回应用详情页。
     */
    fun vendorBackgroundCandidates(manufacturer: String?, brand: String? = null): List<Candidate> {
        val keys = listOfNotNull(manufacturer, brand)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        fun matches(vararg names: String): Boolean = names.any { it in keys }

        val candidates = mutableListOf<Candidate>()
        fun add(packageName: String, className: String) {
            candidates += Candidate(packageName, className)
        }

        if (matches("xiaomi", "redmi", "poco")) {
            add("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        }
        if (matches("honor")) {
            add("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
            add("com.hihonor.systemmanager", "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity")
        }
        // 老款荣耀仍在用华为移动服务的系统管理器，所以两个品牌共用这一组。
        if (matches("huawei", "honor")) {
            add("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
            add("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity")
        }
        if (matches("vivo", "iqoo")) {
            add("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
            add("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager")
            add("com.iqoo.secure", "com.iqoo.secure.safeguard.PurviewTabActivity")
        }
        if (matches("oppo", "realme")) {
            add("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
            add("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity")
            add("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity")
            add("com.coloros.oppoguardelf", "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity")
        }
        if (matches("oneplus")) {
            add("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity")
            add("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
        }
        if (matches("samsung")) {
            add("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity")
            add("com.samsung.android.sm", "com.samsung.android.sm.ui.battery.BatteryActivity")
        }
        return candidates.distinct()
    }

    /**
     * 打开厂商后台管理页；逐个候选尝试，都打不开则退回应用详情页。
     * 返回是否成功拉起了某个页面。
     */
    fun openBackgroundSettings(context: Context): Boolean {
        val attempts = vendorBackgroundCandidates(Build.MANUFACTURER, Build.BRAND)
            .map { Intent().setComponent(ComponentName(it.packageName, it.className)) } +
            appDetailsIntent(context)
        for (intent in attempts) {
            if (start(context, intent)) return true
        }
        return false
    }

    fun start(context: Context, intent: Intent): Boolean =
        runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.onFailure { AppLog.w("BackgroundAccess", "无法打开系统页面：${intent.component ?: intent.action}", it) }
            .getOrDefault(false)
}
