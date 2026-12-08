package com.acgurl.cucbell.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface StudentProfileDao {
    @Query("SELECT * FROM student_profile LIMIT 1")
    fun observeProfile(): Flow<StudentProfileEntity?>

    @Query("SELECT * FROM student_profile LIMIT 1")
    suspend fun getProfile(): StudentProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: StudentProfileEntity)

    @Query("DELETE FROM student_profile")
    suspend fun clearAll()
}

@Dao
interface SemesterDao {
    @Query("SELECT * FROM semesters WHERE isCurrent = 1 LIMIT 1")
    fun observeCurrent(): Flow<SemesterEntity?>

    @Query("SELECT * FROM semesters WHERE isCurrent = 1 LIMIT 1")
    suspend fun getCurrent(): SemesterEntity?

    @Query("UPDATE semesters SET isCurrent = 0")
    suspend fun clearCurrentFlags()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(semester: SemesterEntity)

    @Transaction
    suspend fun setCurrentSemester(semester: SemesterEntity) {
        clearCurrentFlags()
        upsert(semester.copy(isCurrent = true))
    }

    @Query("DELETE FROM semesters")
    suspend fun clearAll()
}

@Dao
interface PeriodDao {
    @Query("SELECT * FROM periods WHERE xnxqdm = :termCode ORDER BY periodIndex ASC")
    fun observeForTerm(termCode: String): Flow<List<PeriodEntity>>

    @Query("SELECT * FROM periods WHERE xnxqdm = :termCode ORDER BY periodIndex ASC")
    suspend fun getForTerm(termCode: String): List<PeriodEntity>

    @Query("DELETE FROM periods WHERE xnxqdm = :termCode")
    suspend fun deleteForTerm(termCode: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(periods: List<PeriodEntity>)

    @Query("DELETE FROM periods")
    suspend fun clearAll()
}

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses WHERE xnxqdm = :termCode ORDER BY displayName ASC")
    fun observeForTerm(termCode: String): Flow<List<CourseEntity>>

    @Query("DELETE FROM courses WHERE xnxqdm = :termCode")
    suspend fun deleteForTerm(termCode: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(courses: List<CourseEntity>)

    @Query("DELETE FROM courses")
    suspend fun clearAll()
}

@Dao
interface ClassEventDao {
    @Query("SELECT * FROM class_events WHERE date = :date ORDER BY startTime ASC, startPeriod ASC")
    fun observeByDate(date: String): Flow<List<ClassEventEntity>>

    @Query(
        "SELECT * FROM class_events WHERE date >= :fromDate AND date <= :toDate " +
            "ORDER BY date ASC, startTime ASC, startPeriod ASC",
    )
    fun observeInDateRange(fromDate: String, toDate: String): Flow<List<ClassEventEntity>>

    @Query(
        "SELECT * FROM class_events WHERE date >= :fromDate AND date <= :toDate " +
            "ORDER BY date ASC, startTime ASC, startPeriod ASC",
    )
    suspend fun getInDateRange(fromDate: String, toDate: String): List<ClassEventEntity>

    @Query("SELECT * FROM class_events WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ClassEventEntity?

    @Query(
        "SELECT * FROM class_events WHERE xnxqdm = :termCode AND weekNo = :weekNo " +
            "ORDER BY weekday ASC, startPeriod ASC",
    )
    fun observeByTermAndWeek(termCode: String, weekNo: Int): Flow<List<ClassEventEntity>>

    @Query(
        "SELECT * FROM class_events WHERE xnxqdm = :termCode " +
            "ORDER BY weekday ASC, startTime ASC, startPeriod ASC",
    )
    suspend fun getAllForTerm(termCode: String): List<ClassEventEntity>

    @Query("DELETE FROM class_events WHERE xnxqdm = :termCode")
    suspend fun deleteForTerm(termCode: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(events: List<ClassEventEntity>)

    @Query("DELETE FROM class_events")
    suspend fun clearAll()
}

@Dao
interface AdjustmentDao {
    @Query("SELECT * FROM adjustments WHERE xnxqdm = :termCode ORDER BY appliedAt DESC")
    fun observeForTerm(termCode: String): Flow<List<AdjustmentEntity>>

    @Query("DELETE FROM adjustments WHERE xnxqdm = :termCode")
    suspend fun deleteForTerm(termCode: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(adjustments: List<AdjustmentEntity>)

    @Query("DELETE FROM adjustments")
    suspend fun clearAll()
}

@Dao
interface TodoDao {
    @Query("SELECT * FROM todos ORDER BY CASE WHEN endAtEpoch IS NULL THEN 1 ELSE 0 END, endAtEpoch ASC")
    fun observeAll(): Flow<List<TodoEntity>>

    @Query("SELECT * FROM todos ORDER BY CASE WHEN endAtEpoch IS NULL THEN 1 ELSE 0 END, endAtEpoch ASC")
    suspend fun getAll(): List<TodoEntity>

    @Query("SELECT * FROM todos WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TodoEntity?

    @Query("SELECT id FROM todos WHERE isImportant = 1")
    suspend fun getImportantIds(): List<Long>

    @Query("UPDATE todos SET isImportant = :important WHERE id = :id")
    suspend fun setImportant(id: Long, important: Boolean)

    @Query("DELETE FROM todos")
    suspend fun clearAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(todos: List<TodoEntity>)

    @Transaction
    suspend fun replaceAllPreservingImportance(todos: List<TodoEntity>) {
        clearAll()
        if (todos.isNotEmpty()) insertAll(todos)
    }
}

@Dao
interface AlarmLedgerDao {
    @Query("SELECT * FROM alarm_ledger ORDER BY triggerAtEpoch ASC")
    fun observeAll(): Flow<List<AlarmLedgerEntity>>

    @Query("SELECT * FROM alarm_ledger ORDER BY triggerAtEpoch ASC")
    suspend fun getAll(): List<AlarmLedgerEntity>

    @Query("SELECT * FROM alarm_ledger WHERE status = :status ORDER BY triggerAtEpoch ASC")
    suspend fun getByStatus(status: String): List<AlarmLedgerEntity>

    @Query("SELECT COUNT(*) FROM alarm_ledger WHERE status = 'PENDING'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM alarm_ledger WHERE status = 'WRITTEN'")
    fun observeWrittenCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<AlarmLedgerEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: AlarmLedgerEntity)

    @Query("UPDATE alarm_ledger SET status = :status WHERE dedupKey = :dedupKey")
    suspend fun updateStatus(dedupKey: String, status: String)

    @Query("UPDATE alarm_ledger SET status = 'EXPIRED' WHERE dedupKey IN (:keys)")
    suspend fun markExpired(keys: List<String>)

    @Query("DELETE FROM alarm_ledger WHERE dedupKey IN (:keys)")
    suspend fun deleteByKeys(keys: List<String>)

    @Query("DELETE FROM alarm_ledger")
    suspend fun clearAll()
}

@Dao
interface SyncStateDao {
    @Query("SELECT * FROM sync_state")
    fun observeAll(): Flow<List<SyncStateEntity>>

    @Query("SELECT * FROM sync_state WHERE key = :key LIMIT 1")
    suspend fun get(key: String): SyncStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: SyncStateEntity)

    @Query("DELETE FROM sync_state WHERE key = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM sync_state")
    suspend fun clearAll()
}
