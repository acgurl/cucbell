package com.acgurl.cucbell.ui.campus

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.ExamItem
import com.acgurl.cucbell.parsing.ExamSnapshot
import com.acgurl.cucbell.parsing.Term
import com.acgurl.cucbell.reminder.TodoLiveNotificationManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

/**
 * 考试安排 ViewModel（本科教务 studentWdksapApp + 考前闹钟 / 实况小窗联动）。
 */
class ExamsViewModel(application: Application) : AndroidViewModel(application) {

    data class ExamsUiState(
        val terms: List<Term> = emptyList(),
        val selectedTermCode: String? = null,
        val examSnapshot: ExamSnapshot? = null,
        val refreshing: Boolean = false,
        val casNeedsRenew: Boolean = false,
        val statusMessage: String? = null,
    )

    private val refreshingState = MutableStateFlow(false)
    private val statusMessageState = MutableStateFlow<String?>(null)
    private val repo = AppGraph.academicRepository

    val uiState: StateFlow<ExamsUiState> = combine(
        repo.snapshot,
        refreshingState,
        statusMessageState,
    ) { snap, refreshing, message ->
        ExamsUiState(
            terms = snap.terms,
            selectedTermCode = snap.selectedExamTermCode ?: snap.examSnapshot?.termCode,
            examSnapshot = snap.examSnapshot,
            refreshing = refreshing,
            casNeedsRenew = snap.casNeedsRenew,
            statusMessage = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ExamsUiState(),
    )

    init {
        viewModelScope.launch {
            repo.ensureLoaded()
            val cached = repo.snapshot.value.examSnapshot
            if (cached == null) {
                refresh()
            } else {
                runCatching { repo.refreshExamsIfStale() }
            }
        }
    }

    fun refresh(termCode: String? = uiState.value.selectedTermCode) {
        if (refreshingState.value) return
        viewModelScope.launch {
            refreshingState.value = true
            statusMessageState.value = null
            runCatching { repo.refreshExams(termCode) }
                .onFailure { err ->
                    statusMessageState.value = when (err) {
                        is UpstreamException.SessionExpired -> appString(R.string.ui_exams_022)
                        else -> appString(R.string.ui_exams_023, err.message ?: appString(R.string.ui_academic_051))
                    }
                }
            refreshingState.value = false
        }
    }

    fun selectTerm(termCode: String) {
        if (termCode == uiState.value.selectedTermCode && uiState.value.examSnapshot != null) return
        refresh(termCode)
    }

    fun createExamAlarm(exam: ExamItem, activityContext: Context) {
        viewModelScope.launch {
            val ok = AppGraph.alarmLedgerManager.createExamAlarm(exam, activityContext)
            statusMessageState.value = if (ok) {
                appString(R.string.ui_exams_024, exam.courseName)
            } else {
                appString(R.string.ui_exams_025)
            }
        }
    }

    fun showExamInLiveIsland(exam: ExamItem, context: Context) {
        viewModelScope.launch {
            val liveEnabled = AppGraph.settingsRepository.current().todoLiveUpdatesEnabled
            val result = TodoLiveNotificationManager.postExamReminder(
                context = context,
                exam = exam,
                liveUpdatesEnabled = liveEnabled,
            )
            statusMessageState.value = when {
                result.reason == "missing_post_notifications" -> appString(R.string.ui_exams_026)
                result.reason == "expired_or_no_time" -> appString(R.string.ui_exams_027)
                !result.posted -> appString(R.string.ui_exams_028)
                result.liveUpdateRequested && result.systemPromotedAllowed -> appString(R.string.ui_exams_029)
                else -> appString(R.string.ui_exams_030)
            }
        }
    }

    fun clearStatusMessage() {
        statusMessageState.value = null
    }
}
