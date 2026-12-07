package com.acgurl.cucbell.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction

/**
 * 本地持久化数据库（设计 §7.1）。
 * 覆盖课表事件流、节次、学期、学籍、调停补、畅课待办、闹钟台账与同步状态。
 */
@Database(
    entities = [
        StudentProfileEntity::class,
        SemesterEntity::class,
        PeriodEntity::class,
        CourseEntity::class,
        ClassEventEntity::class,
        AdjustmentEntity::class,
        TodoEntity::class,
        AlarmLedgerEntity::class,
        SyncStateEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun studentProfileDao(): StudentProfileDao
    abstract fun semesterDao(): SemesterDao
    abstract fun periodDao(): PeriodDao
    abstract fun courseDao(): CourseDao
    abstract fun classEventDao(): ClassEventDao
    abstract fun adjustmentDao(): AdjustmentDao
    abstract fun todoDao(): TodoDao
    abstract fun alarmLedgerDao(): AlarmLedgerDao
    abstract fun syncStateDao(): SyncStateDao

    /** 教务全量数据原子替换，避免 UI 在写入过程中读到半截状态。 */
    suspend fun replaceTimetableData(
        termCode: String,
        semester: SemesterEntity,
        profile: StudentProfileEntity?,
        periods: List<PeriodEntity>,
        courses: List<CourseEntity>,
        events: List<ClassEventEntity>,
        adjustments: List<AdjustmentEntity>,
    ) {
        withTransaction {
            semesterDao().setCurrentSemester(semester)
            if (profile != null) {
                studentProfileDao().clearAll()
                studentProfileDao().upsert(profile)
            }
            periodDao().deleteForTerm(termCode)
            if (periods.isNotEmpty()) periodDao().insertAll(periods)

            courseDao().deleteForTerm(termCode)
            if (courses.isNotEmpty()) courseDao().insertAll(courses)

            classEventDao().deleteForTerm(termCode)
            if (events.isNotEmpty()) classEventDao().insertAll(events)

            adjustmentDao().deleteForTerm(termCode)
            if (adjustments.isNotEmpty()) adjustmentDao().insertAll(adjustments)
        }
    }

    /** 登出全清用户数据（设计 §8.1 登出链）。 */
    suspend fun clearAllUserData() {
        withTransaction {
            studentProfileDao().clearAll()
            semesterDao().clearAll()
            periodDao().clearAll()
            courseDao().clearAll()
            classEventDao().clearAll()
            adjustmentDao().clearAll()
            todoDao().clearAll()
            alarmLedgerDao().clearAll()
            syncStateDao().clearAll()
        }
    }

    companion object {
        fun build(context: Context): AppDatabase = Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "cucbell.db",
        )
            .addMigrations(*Migrations.ALL)
            .build()
    }
}
