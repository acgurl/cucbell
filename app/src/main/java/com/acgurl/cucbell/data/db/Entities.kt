package com.acgurl.cucbell.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 学籍档案表（设计 §7.1）。 */
@Entity(tableName = "student_profile")
data class StudentProfileEntity(
    @PrimaryKey val xh: String,
    val name: String,
    val college: String? = null,
    val major: String? = null,
    val className: String? = null,
)

/** 学期配置表（设计 §7.1）。 */
@Entity(tableName = "semesters")
data class SemesterEntity(
    @PrimaryKey val xnxqdm: String,
    val name: String? = null,
    val termStart: String? = null,
    val totalWeeks: Int,
    val teachingWeeks: Int,
    val isCurrent: Boolean,
)

/** 节次时间表（设计 §7.1）。 */
@Entity(
    tableName = "periods",
    indices = [Index(value = ["xnxqdm"])],
)
data class PeriodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val xnxqdm: String,
    val periodIndex: Int,
    val name: String? = null,
    val startTime: String,
    val endTime: String,
)

/** 课程分组表（设计 §7.1）。 */
@Entity(
    tableName = "courses",
    indices = [Index(value = ["xnxqdm"])],
)
data class CourseEntity(
    @PrimaryKey val teachingClassId: String,
    val xnxqdm: String,
    val courseCode: String? = null,
    val sectionNumber: String? = null,
    val courseName: String? = null,
    val displayName: String? = null,
    val credits: Double? = null,
    val hours: Double? = null,
    val teachersText: String? = null,
    val category: String? = null,
    val nature: String? = null,
)

/** 展开后的课程事件流（提醒引擎与周课表网格的直接输入，设计 §7.1）。 */
@Entity(
    tableName = "class_events",
    indices = [
        Index(value = ["date"]),
        Index(value = ["xnxqdm", "weekNo"]),
    ],
)
data class ClassEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val teachingClassId: String,
    val xnxqdm: String,
    val courseCode: String? = null,
    val courseName: String,
    val displayName: String,
    val date: String,
    val startTime: String,
    val endTime: String,
    val startPeriod: Int,
    val endPeriod: Int,
    val room: String? = null,
    val teacher: String? = null,
    val weekNo: Int,
    val weekday: Int,
    val isAdjusted: Boolean,
)

/** 调停补历史表（UI 展示变更记录，设计 §5.1）。 */
@Entity(
    tableName = "adjustments",
    indices = [Index(value = ["xnxqdm"])],
)
data class AdjustmentEntity(
    @PrimaryKey val wid: String,
    val xnxqdm: String,
    val courseCode: String? = null,
    val courseName: String,
    val sectionNumber: String? = null,
    val teachingClassId: String? = null,
    val type: String,
    val typeLabel: String,
    val appliedAt: String? = null,
    val fromSummary: String,
    val toSummary: String,
)

/** 畅课待办表（设计 §7.1；endAtEpoch 为 UTC 解析后 epoch 毫秒）。 */
@Entity(
    tableName = "todos",
    indices = [Index(value = ["endAtEpoch"])],
)
data class TodoEntity(
    @PrimaryKey val id: Long,
    val courseId: Long? = null,
    val courseName: String? = null,
    val courseCode: String? = null,
    val title: String,
    val type: String? = null,
    val endTimeRaw: String? = null,
    val endAtEpoch: Long? = null,
    val isLocked: Boolean? = null,
    val isImportant: Boolean = false,
    val lastSeenAt: Long,
)

/** 闹钟台账表（设计 §6.5 / §7.1）。 */
@Entity(
    tableName = "alarm_ledger",
    indices = [Index(value = ["status"])],
)
data class AlarmLedgerEntity(
    @PrimaryKey val dedupKey: String,
    val type: String,
    val label: String,
    val triggerAtEpoch: Long,
    val hour: Int,
    val minute: Int,
    val weekday: Int? = null,
    val writtenAt: Long? = null,
    val status: String,
) {
    companion object {
        const val TYPE_EARLY_EIGHT = "EARLY_EIGHT"
        const val TYPE_WEEKLY_EARLY_EIGHT = "WEEKLY_EARLY_EIGHT"
        const val TYPE_TODO_ALARM = "TODO_ALARM"
        const val TYPE_EXAM_ALARM = "EXAM_ALARM"

        const val STATUS_WRITTEN = "WRITTEN"
        const val STATUS_PENDING = "PENDING"
        const val STATUS_EXPIRED = "EXPIRED"
        const val STATUS_DISMISSED = "DISMISSED"
    }
}

/** 同步状态键值表（设计 §7.1）。 */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val key: String,
    val value: String,
    val updatedAt: Long,
) {
    companion object {
        const val KEY_BKJW_LAST_SYNC = "bkjw_last_sync"
        const val KEY_LMS_LAST_SYNC = "lms_last_sync"
        const val KEY_LAST_TERM_CODE = "last_term_code"
        const val KEY_NEEDS_RENEW = "needs_renew"
        const val KEY_LAST_ERROR = "last_error"
        const val KEY_UNSCHEDULED_COURSES_JSON = "unscheduled_courses_json"
        const val KEY_TIMETABLE_FINGERPRINT = "timetable_fingerprint"
    }
}
