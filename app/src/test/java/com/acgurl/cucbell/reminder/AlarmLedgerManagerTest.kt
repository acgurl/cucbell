package com.acgurl.cucbell.reminder

import android.content.Context
import com.acgurl.cucbell.data.db.AlarmLedgerDao
import com.acgurl.cucbell.data.db.AlarmLedgerEntity
import com.acgurl.cucbell.data.db.ClassEventDao
import com.acgurl.cucbell.data.db.ClassEventEntity
import com.acgurl.cucbell.data.db.SemesterDao
import com.acgurl.cucbell.data.db.SemesterEntity
import com.acgurl.cucbell.data.db.TodoDao
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.data.settings.AppSettings
import com.acgurl.cucbell.util.Dates
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class AlarmLedgerManagerTest {

    private fun futureEvent(daysAhead: Long, startTime: String = "08:00", courseName: String = "视听语言"): ClassEventEntity {
        val date = LocalDate.now().plusDays(daysAhead)
        return ClassEventEntity(
            teachingClassId = "TC_${date}_$courseName",
            xnxqdm = "2026-2027-1",
            courseCode = "C1",
            courseName = courseName,
            displayName = courseName,
            date = Dates.format(date),
            startTime = startTime,
            endTime = "09:40",
            startPeriod = 1,
            endPeriod = 2,
            room = "48教",
            teacher = "老师",
            weekNo = 13,
            weekday = date.dayOfWeek.value,
            isAdjusted = false,
        )
    }

    private fun buildManager(
        events: MutableList<ClassEventEntity>,
        settingsRef: () -> AppSettings,
        systemClockAvailable: Boolean = true,
    ): Triple<AlarmLedgerManager, FakeAlarmLedgerDao, FakeAlarmWriter> {
        val ledgerDao = FakeAlarmLedgerDao()
        val eventDao = FakeClassEventDao(events)
        val semesterDao = FakeSemesterDao()
        val todoDao = FakeTodoDao()
        val writer = FakeAlarmWriter(systemClockAvailable = systemClockAvailable)
        val dispatcher = UnconfinedTestDispatcher()
        val manager = AlarmLedgerManager(
            alarmLedgerDao = ledgerDao,
            classEventDao = eventDao,
            semesterDao = semesterDao,
            todoDao = todoDao,
            settingsProvider = { settingsRef() },
            alarmWriter = writer,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
        )
        return Triple(manager, ledgerDao, writer)
    }

    @Test
    fun `reconcile never writes alarms even when fallback mode is active`() = runTest {
        val events = mutableListOf(futureEvent(1), futureEvent(2))
        val (manager, ledgerDao, writer) = buildManager(
            events = events,
            settingsRef = { AppSettings() },
            systemClockAvailable = false,
        )

        val summary = manager.reconcile()

        assertEquals(2, summary.desiredCount)
        assertEquals(0, summary.writtenNow)
        assertEquals(2, summary.pendingCount)
        assertEquals(2, summary.newlyPendingCount)
        assertTrue(writer.writtenPlans.isEmpty())
        assertTrue(writer.dismissedLabels.isEmpty())
        assertTrue(ledgerDao.getAll().all { it.status == AlarmLedgerEntity.STATUS_PENDING })
    }

    @Test
    fun `createSingle and flushPendingAlarms write only when explicitly invoked`() = runTest {
        val day1 = futureEvent(1, courseName = "高等数学")
        val day2 = futureEvent(2, courseName = "大学物理")
        val (manager, ledgerDao, writer) = buildManager(
            events = mutableListOf(day1, day2),
            settingsRef = { AppSettings() },
        )

        manager.reconcile()
        assertEquals(0, writer.writtenPlans.size)

        val firstKey = "ee_${day1.date.replace("-", "")}"
        val secondKey = "ee_${day2.date.replace("-", "")}"

        assertTrue(manager.createSingle(firstKey, null))
        assertEquals(listOf(firstKey), writer.writtenPlans.map { it.dedupKey })
        assertEquals(
            AlarmLedgerEntity.STATUS_WRITTEN,
            ledgerDao.getAll().first { it.dedupKey == firstKey }.status,
        )
        assertEquals(
            AlarmLedgerEntity.STATUS_PENDING,
            ledgerDao.getAll().first { it.dedupKey == secondKey }.status,
        )

        val flushed = manager.flushPendingAlarms(null)
        assertEquals(1, flushed)
        assertEquals(listOf(firstKey, secondKey), writer.writtenPlans.map { it.dedupKey })
        assertTrue(ledgerDao.getAll().all { it.status == AlarmLedgerEntity.STATUS_WRITTEN })
    }

    @Test
    fun `dismissSingle on pending skips without invoking system dismiss and stays dismissed`() = runTest {
        val day1 = futureEvent(1)
        val (manager, ledgerDao, writer) = buildManager(
            events = mutableListOf(day1),
            settingsRef = { AppSettings() },
        )

        manager.reconcile()
        val key = "ee_${day1.date.replace("-", "")}"

        val outcome = manager.dismissSingle(key, null)
        assertEquals(AlarmLedgerManager.DismissOutcome.SKIPPED_PENDING, outcome)
        assertTrue(writer.dismissedLabels.isEmpty())
        assertEquals(AlarmLedgerEntity.STATUS_DISMISSED, ledgerDao.getAll().single().status)

        val summaryAfter = manager.reconcile()
        assertEquals(0, summaryAfter.pendingCount)
        assertEquals(0, summaryAfter.newlyPendingCount)
        assertEquals(AlarmLedgerEntity.STATUS_DISMISSED, ledgerDao.getAll().single().status)
    }

    @Test
    fun `dismissAllCuc with only pending entries never calls system dismiss`() = runTest {
        val (manager, ledgerDao, writer) = buildManager(
            events = mutableListOf(futureEvent(1), futureEvent(2)),
            settingsRef = { AppSettings() },
        )

        manager.reconcile()
        val ok = manager.dismissAllCuc(null)

        assertTrue(ok)
        assertFalse(writer.dismissAllCalled)
        assertTrue(writer.dismissedLabels.isEmpty())
        assertTrue(ledgerDao.getAll().all { it.status == AlarmLedgerEntity.STATUS_DISMISSED })
    }

    @Test
    fun `changing settings removes obsolete pending entries without invoking alarm writer`() = runTest {
        var currentSettings = AppSettings(alarmThresholdTime = "09:00")
        val events = mutableListOf(futureEvent(1, startTime = "09:00"))
        val (manager, ledgerDao, writer) = buildManager(
            events = events,
            settingsRef = { currentSettings },
        )

        val first = manager.reconcile()
        assertEquals(1, first.pendingCount)

        currentSettings = currentSettings.copy(alarmThresholdTime = "08:00")
        val second = manager.reconcile()
        assertEquals(0, second.desiredCount)
        assertEquals(0, second.pendingCount)
        assertTrue(ledgerDao.getAll().isEmpty())
        assertTrue(writer.writtenPlans.isEmpty())
        assertTrue(writer.dismissedLabels.isEmpty())
    }

    private class FakeAlarmWriter(
        private val systemClockAvailable: Boolean = true,
    ) : AlarmWriter {
        val writtenPlans = mutableListOf<AlarmPlan>()
        val dismissedLabels = mutableListOf<String>()
        var dismissAllCalled = false

        override fun isSystemClockAvailable(): Boolean = systemClockAvailable
        
        override fun writeAlarm(plan: AlarmPlan, activityContext: Context?): Boolean {
            writtenPlans.add(plan)
            return true
        }

        override fun dismissAlarm(label: String, activityContext: Context?): Boolean {
            dismissedLabels.add(label)
            return true
        }

        override fun openSystemAlarms(activityContext: Context): Boolean = true

        override fun dismissAllCucAlarms(activityContext: Context?): Boolean {
            dismissAllCalled = true
            return true
        }
    }

    private class FakeAlarmLedgerDao : AlarmLedgerDao {
        private val entries = linkedMapOf<String, AlarmLedgerEntity>()

        override fun observeAll(): Flow<List<AlarmLedgerEntity>> = emptyFlow()
        override suspend fun getAll(): List<AlarmLedgerEntity> =
            entries.values.sortedBy { it.triggerAtEpoch }

        override suspend fun getByStatus(status: String): List<AlarmLedgerEntity> =
            entries.values.filter { it.status == status }.sortedBy { it.triggerAtEpoch }

        override fun observePendingCount(): Flow<Int> = emptyFlow()
        override fun observeWrittenCount(): Flow<Int> = emptyFlow()

        override suspend fun upsertAll(entries: List<AlarmLedgerEntity>) {
            entries.forEach { this.entries[it.dedupKey] = it }
        }

        override suspend fun upsert(entry: AlarmLedgerEntity) {
            entries[entry.dedupKey] = entry
        }

        override suspend fun updateStatus(dedupKey: String, status: String) {
            entries[dedupKey]?.let { entries[dedupKey] = it.copy(status = status) }
        }

        override suspend fun markExpired(keys: List<String>) {
            keys.forEach { updateStatus(it, AlarmLedgerEntity.STATUS_EXPIRED) }
        }

        override suspend fun deleteByKeys(keys: List<String>) {
            keys.forEach { entries.remove(it) }
        }

        override suspend fun clearAll() {
            entries.clear()
        }
    }

    private class FakeClassEventDao(
        private val events: MutableList<ClassEventEntity>,
    ) : ClassEventDao {
        override fun observeByDate(date: String): Flow<List<ClassEventEntity>> = emptyFlow()
        override fun observeInDateRange(fromDate: String, toDate: String): Flow<List<ClassEventEntity>> = emptyFlow()
        override suspend fun getInDateRange(fromDate: String, toDate: String): List<ClassEventEntity> =
            events.filter { it.date in fromDate..toDate }

        override suspend fun getById(id: Long): ClassEventEntity? =
            events.firstOrNull { it.id == id }

        override fun observeByTermAndWeek(termCode: String, weekNo: Int): Flow<List<ClassEventEntity>> = emptyFlow()
        override suspend fun getAllForTerm(termCode: String): List<ClassEventEntity> =
            events.filter { it.xnxqdm == termCode }

        override suspend fun deleteForTerm(termCode: String) {
            events.removeAll { it.xnxqdm == termCode }
        }

        override suspend fun insertAll(events: List<ClassEventEntity>) {
            this.events.addAll(events)
        }

        override suspend fun clearAll() {
            events.clear()
        }
    }

    private class FakeSemesterDao : SemesterDao {
        override fun observeCurrent(): Flow<SemesterEntity?> = emptyFlow()
        override suspend fun getCurrent(): SemesterEntity? = null
        override suspend fun clearCurrentFlags() = Unit
        override suspend fun upsert(semester: SemesterEntity) = Unit
        override suspend fun clearAll() = Unit
    }

    private class FakeTodoDao : TodoDao {
        override fun observeAll(): Flow<List<TodoEntity>> = emptyFlow()
        override suspend fun getAll(): List<TodoEntity> = emptyList()
        override suspend fun getById(id: Long): TodoEntity? = null
        override suspend fun getImportantIds(): List<Long> = emptyList()
        override suspend fun setImportant(id: Long, important: Boolean) = Unit
        override suspend fun clearAll() = Unit
        override suspend fun insertAll(todos: List<TodoEntity>) = Unit
    }
}
