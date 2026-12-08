package com.acgurl.cucbell.reminder

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.util.Dates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/**
 * 课程实况通知投递冒烟：在真实 Android 进程里确认通知能落到 NotificationManager。
 * 不依赖登录与课表缓存，用「10 分钟后上课」的预览事件驱动。
 */
@RunWith(AndroidJUnit4::class)
class CourseLiveNotificationSmokeTest {

    @Test
    fun postsCourseLiveNotification() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        runCatching {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        AppGraph.initialize(context)

        val eventId = -2L
        val start = LocalDateTime.now().plusMinutes(10)
        val end = start.plusMinutes(45)
        val event = ClassEventEntity(
            id = eventId,
            teachingClassId = "smoke",
            xnxqdm = "smoke",
            courseName = "课程实况冒烟",
            displayName = "课程实况冒烟",
            date = Dates.format(start.toLocalDate()),
            startTime = Dates.formatTime(start.toLocalTime()),
            endTime = Dates.formatTime(end.toLocalTime()),
            startPeriod = 1,
            endPeriod = 1,
            room = "冒烟教室",
            teacher = null,
            weekNo = 0,
            weekday = start.dayOfWeek.value,
            isAdjusted = false,
        )

        try {
            val result = CourseLiveNotificationManager.postLead(context, event, leadMinutes = 10)
            assertTrue(result.posted)

            val manager = context.getSystemService(NotificationManager::class.java)
            val expectedId = CourseLiveNotificationFormatter.notificationIdForEvent(eventId)
            val posted = manager.activeNotifications.firstOrNull { it.id == expectedId }
            assertTrue(posted != null)
            requireNotNull(posted)

            // Android 16+ 走 Promoted Ongoing 实况路径时必须是 ongoing 通知；
            // 同时确认 extras 带上了课程事件与阶段，供取消/清理使用。
            assertTrue((posted.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
            assertEquals(
                CourseReminderStage.LEAD.wireValue,
                posted.notification.extras.getString(CourseLiveNotificationManager.EXTRA_STAGE),
            )
        } finally {
            CourseLiveNotificationManager.cancel(context, eventId)
        }
    }
}