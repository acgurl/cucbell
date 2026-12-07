package com.acgurl.cucbell.ui.ledger

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.data.db.AlarmLedgerEntity
import com.acgurl.cucbell.reminder.AlarmLedgerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

/**
 * 闹钟台账 ViewModel（设计 §6.5 / §8.1 / M3）。
 */
class LedgerViewModel(application: Application) : AndroidViewModel(application) {

    data class LedgerUiState(
        val entries: List<AlarmLedgerEntity> = emptyList(),
        val systemClockAvailable: Boolean = true,
        val message: String? = null,
    )

    private val messageState = MutableStateFlow<String?>(null)

    val uiState: StateFlow<LedgerUiState> = combine(
        AppGraph.database.alarmLedgerDao().observeAll(),
        messageState,
    ) { entries, message ->
        LedgerUiState(
            entries = entries,
            systemClockAvailable = AppGraph.systemAlarmWriter.isSystemClockAvailable(),
            message = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LedgerUiState(),
    )

    fun flushPending(activityContext: Context) {
        viewModelScope.launch {
            val count = AppGraph.alarmLedgerManager.flushPendingAlarms(activityContext)
            messageState.value = if (count > 0) appString(R.string.ui_home_041, count) else appString(R.string.ui_ledger_026)
        }
    }

    fun createSingle(dedupKey: String, activityContext: Context) {
        viewModelScope.launch {
            val ok = AppGraph.alarmLedgerManager.createSingle(dedupKey, activityContext)
            messageState.value = if (ok) appString(R.string.ui_ledger_027) else appString(R.string.ui_ledger_028)
        }
    }

    fun rewriteWindow(activityContext: Context) {
        viewModelScope.launch {
            val summary = AppGraph.alarmLedgerManager.rewriteWindow(activityContext)
            messageState.value = if (summary.writtenNow > 0) {
                appString(R.string.ui_ledger_029, summary.writtenNow)
            } else {
                appString(R.string.ui_ledger_030)
            }
        }
    }

    fun openSystemAlarms(activityContext: Context) {
        if (!AppGraph.systemAlarmWriter.openSystemAlarms(activityContext)) {
            messageState.value = appString(R.string.ui_ledger_031)
        }
    }

    fun dismissSingle(dedupKey: String, activityContext: Context) {
        viewModelScope.launch {
            val outcome = AppGraph.alarmLedgerManager.dismissSingle(dedupKey, activityContext)
            messageState.value = when (outcome) {
                AlarmLedgerManager.DismissOutcome.SKIPPED_PENDING -> appString(R.string.ui_ledger_032)
                AlarmLedgerManager.DismissOutcome.DISMISSED_SYSTEM -> appString(R.string.ui_ledger_033)
                AlarmLedgerManager.DismissOutcome.DISMISSED_LEDGER_ONLY ->
                    appString(R.string.ui_ledger_034)
                AlarmLedgerManager.DismissOutcome.NOT_FOUND -> appString(R.string.ui_ledger_035)
            }
        }
    }

    fun dismissAllCuc(activityContext: Context) {
        viewModelScope.launch {
            val ok = AppGraph.alarmLedgerManager.dismissAllCuc(activityContext)
            messageState.value = if (ok) {
                appString(R.string.ui_ledger_036)
            } else {
                appString(R.string.ui_ledger_037)
            }
        }
    }

    fun clearMessage() {
        messageState.value = null
    }
}
