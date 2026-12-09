package com.acgurl.cucbell.ui.campus

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.R
import com.acgurl.cucbell.net.MailClient
import com.acgurl.cucbell.net.MailTwoFactorRequired
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.MailDetail
import com.acgurl.cucbell.parsing.MailFolder
import com.acgurl.cucbell.parsing.MailSummary
import com.acgurl.cucbell.parsing.MailSystemFolder
import com.acgurl.cucbell.ui.appString
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface MailDetailLoadState {
    data object Idle : MailDetailLoadState
    data object Loading : MailDetailLoadState
    data class Loaded(val detail: MailDetail) : MailDetailLoadState
    data class Error(
        val message: String,
        val sessionExpired: Boolean = false,
    ) : MailDetailLoadState
}

/**
 * 校内邮箱页状态：文件夹未读数 → 收件列表（分页）→ 详情（BottomSheet）。
 * 失败态显式区分「统一认证/邮箱会话过期」与「业务失败」；短信 2FA 作为第三种独立状态。
 */
data class MailUiState(
    val folders: List<MailFolder> = emptyList(),
    val selectedFolderId: String = MailSystemFolder.INBOX,
    val messages: List<MailSummary> = emptyList(),
    val total: Int = 0,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val errorMessage: String? = null,
    val sessionExpired: Boolean = false,
    val twoFactor: MailClient.SmsChallenge? = null,
    val smsSending: Boolean = false,
    val smsSubmitting: Boolean = false,
    val smsStatus: String? = null,
    val webmailUrl: String? = null,
    val updatedAt: Long? = null,
    val selectedMessage: MailSummary? = null,
    val detailLoadState: MailDetailLoadState = MailDetailLoadState.Idle,
) {
    val selectedFolder: MailFolder?
        get() = folders.firstOrNull { it.id == selectedFolderId }

    val selectedFolderName: String?
        get() = selectedFolder?.name ?: MailSystemFolder.fallbackName(selectedFolderId)
}

class MailViewModel(application: Application) : AndroidViewModel(application) {

    private val client = AppGraph.mailClient

    private val mutableState = MutableStateFlow(MailUiState())
    val uiState: StateFlow<MailUiState> = mutableState.asStateFlow()

    private var listJob: Job? = null
    private var detailJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            update {
                it.copy(
                    loading = true,
                    errorMessage = null,
                    sessionExpired = false,
                    smsStatus = null,
                    detailLoadState = MailDetailLoadState.Idle,
                    selectedMessage = null,
                )
            }
            runCatching { loadFoldersAndPage() }
                .onFailure(::applyFailure)
            update { it.copy(loading = false, loadingMore = false) }
        }
    }

    fun selectFolder(folderId: String) {
        val current = mutableState.value
        if (current.selectedFolderId == folderId) return
        listJob?.cancel()
        listJob = viewModelScope.launch {
            update {
                it.copy(
                    selectedFolderId = folderId,
                    messages = emptyList(),
                    total = 0,
                    loading = true,
                    errorMessage = null,
                    sessionExpired = false,
                )
            }
            runCatching { client.messages(folderId = folderId, start = 0, limit = MailClient.PAGE_SIZE) }
                .onSuccess { page ->
                    update {
                        it.copy(
                            messages = page.items,
                            total = page.total,
                            webmailUrl = client.webmailUrl(),
                            updatedAt = System.currentTimeMillis(),
                        )
                    }
                }
                .onFailure(::applyFailure)
            update { it.copy(loading = false) }
        }
    }

    fun loadMore() {
        val current = mutableState.value
        if (current.loading || current.loadingMore || current.messages.size >= current.total) return
        val folderId = current.selectedFolderId
        val start = current.messages.size
        listJob = viewModelScope.launch {
            update { it.copy(loadingMore = true) }
            runCatching {
                client.messages(folderId = folderId, start = start, limit = MailClient.PAGE_SIZE)
            }.onSuccess { page ->
                val existing = mutableState.value.messages
                val merged = (existing + page.items).distinctBy { it.id }
                update {
                    it.copy(
                        messages = merged,
                        total = maxOf(page.total, merged.size),
                        webmailUrl = client.webmailUrl(),
                    )
                }
            }.onFailure(::applyFailure)
            update { it.copy(loadingMore = false) }
        }
    }

    fun openMessage(item: MailSummary) {
        update {
            it.copy(
                selectedMessage = item,
                detailLoadState = MailDetailLoadState.Loading,
            )
        }
        fetchDetail(item)
    }

    fun refreshSelectedDetail() {
        val item = mutableState.value.selectedMessage ?: return
        fetchDetail(item)
    }

    fun closeMessageDetail() {
        detailJob?.cancel()
        detailJob = null
        update { it.copy(selectedMessage = null, detailLoadState = MailDetailLoadState.Idle) }
    }

    fun sendSmsCode() {
        val challenge = mutableState.value.twoFactor ?: return
        if (mutableState.value.smsSending) return
        viewModelScope.launch {
            update { it.copy(smsSending = true, smsStatus = null) }
            runCatching { client.sendSmsCode(challenge) }
                .onSuccess { result ->
                    when (result) {
                        MailClient.SmsCodeSendResult.SENT ->
                            update { it.copy(smsStatus = appString(R.string.mail_2fa_sent)) }
                        MailClient.SmsCodeSendResult.TOO_FREQUENT ->
                            update { it.copy(smsStatus = appString(R.string.mail_2fa_too_frequent)) }
                        MailClient.SmsCodeSendResult.EXPIRED -> {
                            update { it.copy(smsStatus = appString(R.string.mail_2fa_expired)) }
                            refresh()
                        }
                    }
                }
                .onFailure { err ->
                    if (err is UpstreamException.SessionExpired) {
                        refresh()
                    } else {
                        update {
                            it.copy(
                                smsStatus = err.message
                                    ?: appString(R.string.mail_2fa_send_failed),
                            )
                        }
                    }
                }
            update { it.copy(smsSending = false) }
        }
    }

    fun submitSmsCode(code: String) {
        val challenge = mutableState.value.twoFactor ?: return
        if (mutableState.value.smsSubmitting) return
        val trimmed = code.trim()
        if (!Regex("""^\d{6}$""").matches(trimmed)) {
            update { it.copy(smsStatus = appString(R.string.mail_2fa_invalid_code)) }
            return
        }
        viewModelScope.launch {
            update { it.copy(smsSubmitting = true, smsStatus = appString(R.string.mail_2fa_verifying)) }
            runCatching { client.submitSmsCode(challenge, trimmed) }
                .onSuccess {
                    update {
                        it.copy(
                            twoFactor = null,
                            smsSubmitting = false,
                            smsStatus = null,
                        )
                    }
                    refresh()
                }
                .onFailure { err ->
                    if (err is UpstreamException.SessionExpired) {
                        update { it.copy(smsSubmitting = false, smsStatus = null) }
                        refresh()
                    } else {
                        update {
                            it.copy(
                                smsSubmitting = false,
                                smsStatus = err.message
                                    ?: appString(R.string.mail_2fa_wrong_code),
                            )
                        }
                    }
                }
        }
    }

    fun clearError() {
        update { it.copy(errorMessage = null, sessionExpired = false) }
    }

    fun clearSmsStatus() {
        update { it.copy(smsStatus = null) }
    }

    private suspend fun loadFoldersAndPage() {
        val folders = client.folders()
        val currentFolder = mutableState.value.selectedFolderId
        val selected = folders.firstOrNull { it.id == currentFolder }?.id
            ?: folders.firstOrNull { it.id == MailSystemFolder.INBOX }?.id
            ?: folders.firstOrNull { it.id == MailSystemFolder.DRAFT }?.id
            ?: folders.firstOrNull()?.id
            ?: MailSystemFolder.INBOX
        val page = client.messages(folderId = selected, start = 0, limit = MailClient.PAGE_SIZE)
        update {
            it.copy(
                folders = folders,
                selectedFolderId = selected,
                messages = page.items,
                total = page.total,
                webmailUrl = client.webmailUrl(),
                updatedAt = System.currentTimeMillis(),
                twoFactor = null,
            )
        }
    }

    private fun fetchDetail(item: MailSummary) {
        detailJob?.cancel()
        update { it.copy(detailLoadState = MailDetailLoadState.Loading) }
        detailJob = viewModelScope.launch {
            runCatching { client.detail(item.id) }
                .onSuccess { detail ->
                    if (mutableState.value.selectedMessage?.id == item.id) {
                        update {
                            it.copy(
                                detailLoadState = MailDetailLoadState.Loaded(detail),
                                webmailUrl = client.webmailUrl() ?: it.webmailUrl,
                            )
                        }
                    }
                }
                .onFailure { err ->
                    if (mutableState.value.selectedMessage?.id == item.id) {
                        update {
                            it.copy(
                                detailLoadState = MailDetailLoadState.Error(
                                    message = err.message
                                        ?: appString(R.string.mail_detail_load_failed),
                                    sessionExpired = err is UpstreamException.SessionExpired,
                                ),
                            )
                        }
                    }
                }
        }
    }

    private fun applyFailure(err: Throwable) {
        if (err is MailTwoFactorRequired) {
            update {
                it.copy(
                    twoFactor = err.challenge,
                    loading = false,
                    loadingMore = false,
                    errorMessage = null,
                    sessionExpired = false,
                )
            }
            return
        }
        update {
            it.copy(
                errorMessage = err.message ?: appString(R.string.mail_error_unknown),
                sessionExpired = err is UpstreamException.SessionExpired,
            )
        }
    }

    private inline fun update(block: (MailUiState) -> MailUiState) {
        mutableState.value = block(mutableState.value)
    }
}