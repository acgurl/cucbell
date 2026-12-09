package com.acgurl.cucbell.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提醒链路自检测试：各类问题的触发条件与级别。
 */
class ReminderHealthTest {

    private val hourMillis = 3_600_000L
    private val now = 1_800_000_000_000L

    private fun input(
        loggedIn: Boolean = true,
        notificationsEnabled: Boolean = true,
        notificationGranted: Boolean = true,
        liveUpdateSupported: Boolean = true,
        liveUpdateAllowed: Boolean = true,
        batteryUnrestricted: Boolean = true,
        syncIntervalHours: Int = 6,
        lastBackgroundSyncAt: Long = now - hourMillis,
    ) = ReminderHealthInput(
        loggedIn = loggedIn,
        notificationsEnabled = notificationsEnabled,
        notificationGranted = notificationGranted,
        liveUpdateSupported = liveUpdateSupported,
        liveUpdateAllowed = liveUpdateAllowed,
        batteryUnrestricted = batteryUnrestricted,
        syncIntervalHours = syncIntervalHours,
        lastBackgroundSyncAt = lastBackgroundSyncAt,
    )

    @Test
    fun `healthy input reports nothing`() {
        val issues = ReminderHealth.evaluate(input(), now)

        assertTrue(issues.isEmpty())
        assertEquals(ReminderHealthLevel.OK, ReminderHealth.overall(issues))
    }

    @Test
    fun `missing permission hides the app level switch issue`() {
        val issues = ReminderHealth.evaluate(
            input(notificationGranted = false, notificationsEnabled = false),
            now,
        )

        assertTrue(issues.any { it.code == ReminderHealthCode.NOTIFICATION_PERMISSION_MISSING })
        assertFalse(issues.any { it.code == ReminderHealthCode.NOTIFICATIONS_DISABLED })
        assertEquals(ReminderHealthLevel.ERROR, ReminderHealth.overall(issues))
    }

    @Test
    fun `app level switch is reported only when permission is granted`() {
        val issues = ReminderHealth.evaluate(input(notificationsEnabled = false), now)

        assertEquals(listOf(ReminderHealthCode.NOTIFICATIONS_DISABLED), issues.map { it.code })
    }

    @Test
    fun `restricted battery and disabled live updates are warnings`() {
        val issues = ReminderHealth.evaluate(
            input(batteryUnrestricted = false, liveUpdateAllowed = false),
            now,
        )

        assertEquals(
            setOf(ReminderHealthCode.LIVE_UPDATES_NOT_ALLOWED, ReminderHealthCode.BATTERY_RESTRICTED),
            issues.map { it.code }.toSet(),
        )
        assertTrue(issues.all { it.level == ReminderHealthLevel.WARN })
        assertEquals(ReminderHealthLevel.WARN, ReminderHealth.overall(issues))
    }

    @Test
    fun `live update check is skipped where the platform has no live updates`() {
        val issues = ReminderHealth.evaluate(
            input(liveUpdateSupported = false, liveUpdateAllowed = false),
            now,
        )

        assertTrue(issues.isEmpty())
    }

    @Test
    fun `background sync counts as stale after two intervals plus grace`() {
        // 6 小时间隔：宽限到 12 小时 30 分
        assertFalse(ReminderHealth.backgroundStale(input(lastBackgroundSyncAt = now - 12 * hourMillis), now))
        assertTrue(ReminderHealth.backgroundStale(input(lastBackgroundSyncAt = now - 13 * hourMillis), now))

        val issues = ReminderHealth.evaluate(input(lastBackgroundSyncAt = now - 30 * hourMillis), now)
        val stale = issues.single { it.code == ReminderHealthCode.BACKGROUND_STALE }
        assertEquals(ReminderHealthLevel.ERROR, stale.level)
        assertEquals(ReminderHealthAction.SYNC_NOW, stale.action)
    }

    @Test
    fun `background work is only expected when logged in`() {
        val neverObserved = ReminderHealth.evaluate(input(lastBackgroundSyncAt = 0L), now)
        assertEquals(listOf(ReminderHealthCode.BACKGROUND_NOT_OBSERVED), neverObserved.map { it.code })

        assertTrue(ReminderHealth.evaluate(input(loggedIn = false, lastBackgroundSyncAt = 0L), now).isEmpty())
        assertFalse(
            ReminderHealth.backgroundStale(input(loggedIn = false, lastBackgroundSyncAt = now - 99 * hourMillis), now),
        )
    }
}
