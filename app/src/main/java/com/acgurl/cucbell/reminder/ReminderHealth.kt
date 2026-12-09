package com.acgurl.cucbell.reminder

/**
 * 提醒链路健康度输入：全部是本机可直接读到的事实，不依赖任何网络请求。
 */
data class ReminderHealthInput(
    val loggedIn: Boolean,
    val notificationsEnabled: Boolean,
    val notificationGranted: Boolean,
    val liveUpdateSupported: Boolean,
    val liveUpdateAllowed: Boolean,
    val batteryUnrestricted: Boolean,
    val syncIntervalHours: Int,
    /** 最近一次后台周期同步成功的时刻；0 表示尚未观察到。 */
    val lastBackgroundSyncAt: Long,
)

enum class ReminderHealthLevel { OK, WARN, ERROR }

enum class ReminderHealthAction {
    NONE,
    NOTIFICATION_SETTINGS,
    LIVE_UPDATE_SETTINGS,
    BATTERY_SETTINGS,
    SYNC_NOW,
}

/** 问题种类。文案在 UI 层映射，规划器本身保持纯函数。 */
enum class ReminderHealthCode {
    NOTIFICATIONS_DISABLED,
    NOTIFICATION_PERMISSION_MISSING,
    LIVE_UPDATES_NOT_ALLOWED,
    BATTERY_RESTRICTED,
    BACKGROUND_STALE,
    BACKGROUND_NOT_OBSERVED,
}

data class ReminderHealthIssue(
    val code: ReminderHealthCode,
    val level: ReminderHealthLevel,
    val action: ReminderHealthAction,
)

/**
 * 提醒链路自检（纯函数）：把「提醒为什么可能收不到」拆成一项项可处理的检查。
 */
object ReminderHealth {

    /** 后台同步超过「间隔 × 2 + 30 分钟宽限」没成功，视为后台任务没有按时运行。 */
    fun backgroundStale(input: ReminderHealthInput, nowEpoch: Long): Boolean {
        if (!input.loggedIn || input.lastBackgroundSyncAt <= 0L) return false
        val allowance = input.syncIntervalHours.coerceAtLeast(1) * 2L * HOUR_MILLIS + GRACE_MILLIS
        return nowEpoch - input.lastBackgroundSyncAt > allowance
    }

    fun evaluate(input: ReminderHealthInput, nowEpoch: Long): List<ReminderHealthIssue> {
        val issues = mutableListOf<ReminderHealthIssue>()

        if (!input.notificationGranted) {
            issues += ReminderHealthIssue(
                code = ReminderHealthCode.NOTIFICATION_PERMISSION_MISSING,
                level = ReminderHealthLevel.ERROR,
                action = ReminderHealthAction.NOTIFICATION_SETTINGS,
            )
        } else if (!input.notificationsEnabled) {
            issues += ReminderHealthIssue(
                code = ReminderHealthCode.NOTIFICATIONS_DISABLED,
                level = ReminderHealthLevel.ERROR,
                action = ReminderHealthAction.NONE,
            )
        }

        if (input.liveUpdateSupported && !input.liveUpdateAllowed) {
            issues += ReminderHealthIssue(
                code = ReminderHealthCode.LIVE_UPDATES_NOT_ALLOWED,
                level = ReminderHealthLevel.WARN,
                action = ReminderHealthAction.LIVE_UPDATE_SETTINGS,
            )
        }

        if (!input.batteryUnrestricted) {
            issues += ReminderHealthIssue(
                code = ReminderHealthCode.BATTERY_RESTRICTED,
                level = ReminderHealthLevel.WARN,
                action = ReminderHealthAction.BATTERY_SETTINGS,
            )
        }

        if (input.loggedIn) {
            if (backgroundStale(input, nowEpoch)) {
                issues += ReminderHealthIssue(
                    code = ReminderHealthCode.BACKGROUND_STALE,
                    level = ReminderHealthLevel.ERROR,
                    action = ReminderHealthAction.SYNC_NOW,
                )
            } else if (input.lastBackgroundSyncAt <= 0L) {
                issues += ReminderHealthIssue(
                    code = ReminderHealthCode.BACKGROUND_NOT_OBSERVED,
                    level = ReminderHealthLevel.WARN,
                    action = ReminderHealthAction.NONE,
                )
            }
        }

        return issues
    }

    fun overall(issues: List<ReminderHealthIssue>): ReminderHealthLevel = when {
        issues.any { it.level == ReminderHealthLevel.ERROR } -> ReminderHealthLevel.ERROR
        issues.any { it.level == ReminderHealthLevel.WARN } -> ReminderHealthLevel.WARN
        else -> ReminderHealthLevel.OK
    }

    private const val HOUR_MILLIS = 60L * 60L * 1_000L
    private const val GRACE_MILLIS = 30L * 60L * 1_000L
}
