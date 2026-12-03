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
            messageState.value = if (count > 0) "已创建 $count 条闹钟到系统时钟" else "当前无待创建闹钟"
        }
    }

    fun createSingle(dedupKey: String, activityContext: Context) {
        viewModelScope.launch {
            val ok = AppGraph.alarmLedgerManager.createSingle(dedupKey, activityContext)
            messageState.value = if (ok) "已创建闹钟到系统时钟" else "创建失败或该闹钟已过期"
        }
    }

    fun rewriteWindow(activityContext: Context) {
        viewModelScope.launch {
            val summary = AppGraph.alarmLedgerManager.rewriteWindow(activityContext)
            messageState.value = if (summary.writtenNow > 0) {
                "已重新创建 ${summary.writtenNow} 条闹钟"
            } else {
                "当前窗口内暂无可创建的闹钟"
            }
        }
    }

    fun openSystemAlarms(activityContext: Context) {
        if (!AppGraph.systemAlarmWriter.openSystemAlarms(activityContext)) {
            messageState.value = "无法打开系统时钟应用"
        }
    }

    fun dismissSingle(dedupKey: String, activityContext: Context) {
        viewModelScope.launch {
            val outcome = AppGraph.alarmLedgerManager.dismissSingle(dedupKey, activityContext)
            messageState.value = when (outcome) {
                AlarmLedgerManager.DismissOutcome.SKIPPED_PENDING -> "已跳过该待建闹钟"
                AlarmLedgerManager.DismissOutcome.DISMISSED_SYSTEM -> "已请求系统时钟解除该闹钟"
                AlarmLedgerManager.DismissOutcome.DISMISSED_LEDGER_ONLY ->
                    "系统时钟不支持按标签解除，台账已标记移除，请核对时钟 App"
                AlarmLedgerManager.DismissOutcome.NOT_FOUND -> "未找到该闹钟记录"
            }
        }
    }

    fun dismissAllCuc(activityContext: Context) {
        viewModelScope.launch {
            val ok = AppGraph.alarmLedgerManager.dismissAllCuc(activityContext)
            messageState.value = if (ok) {
                "已请求清理全部 [CUC] 闹钟"
            } else {
                "部分闹钟可能无法自动解除，请打开系统时钟核对 [CUC] 标签闹钟"
            }
        }
    }

    fun clearMessage() {
        messageState.value = null
    }
}
