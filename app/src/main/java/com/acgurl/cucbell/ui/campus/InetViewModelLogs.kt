package com.acgurl.cucbell.ui.campus

import com.acgurl.cucbell.sync.*

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.InetClient
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.InetAuthLogItem
import com.acgurl.cucbell.parsing.InetCenterData
import com.acgurl.cucbell.parsing.InetDetailLogItem
import com.acgurl.cucbell.parsing.InetHomeData
import com.acgurl.cucbell.parsing.InetMacAuthData
import com.acgurl.cucbell.parsing.InetPackagesSummary
import com.acgurl.cucbell.parsing.InetPayLogItem
import com.acgurl.cucbell.parsing.InetSuspensionData
import com.acgurl.cucbell.sync.CampusRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

internal fun InetViewModel.loadDetailLogs(page: Int, append: Boolean) {
        logsJob?.cancel()
        logsJob = viewModelScope.launch {
            loadingFlagsState.value = if (append) {
                loadingFlagsState.value.copy(loadingMoreLogs = true)
            } else {
                loadingFlagsState.value.copy(loadingLogs = true)
            }
            runCatching { repo.loadInetDetailLogs(page = page, pageSize = 15) }
                .onSuccess { res ->
                    val merged = if (append) detailSnapState.value.items + res.items else res.items
                    detailSnapState.value = DetailLogSnapshot(
                        items = merged,
                        page = res.page,
                        totalPages = res.totalPages,
                        total = res.total,
                    )
                }
                .onFailure { err ->
                    handleInetFailure(err, PendingInetAction.LoadDetailLogs(page, append))
                }
            loadingFlagsState.value = loadingFlagsState.value.copy(loadingLogs = false, loadingMoreLogs = false)
        }
    }

internal fun InetViewModel.loadPayLogs(page: Int, append: Boolean) {
        logsJob?.cancel()
        logsJob = viewModelScope.launch {
            loadingFlagsState.value = if (append) {
                loadingFlagsState.value.copy(loadingMoreLogs = true)
            } else {
                loadingFlagsState.value.copy(loadingLogs = true)
            }
            runCatching { repo.loadInetPayLogs(page = page, pageSize = 15) }
                .onSuccess { res ->
                    val merged = if (append) paySnapState.value.items + res.items else res.items
                    paySnapState.value = PayLogSnapshot(
                        items = merged,
                        page = res.page,
                        totalPages = res.totalPages,
                        total = res.total,
                    )
                }
                .onFailure { err ->
                    handleInetFailure(err, PendingInetAction.LoadPayLogs(page, append))
                }
            loadingFlagsState.value = loadingFlagsState.value.copy(loadingLogs = false, loadingMoreLogs = false)
        }
    }

internal fun InetViewModel.loadAuthLogs(page: Int, append: Boolean) {
        logsJob?.cancel()
        logsJob = viewModelScope.launch {
            loadingFlagsState.value = if (append) {
                loadingFlagsState.value.copy(loadingMoreLogs = true)
            } else {
                loadingFlagsState.value.copy(loadingLogs = true)
            }
            runCatching { repo.loadInetAuthLogs(page = page, pageSize = 15) }
                .onSuccess { res ->
                    val merged = if (append) authSnapState.value.items + res.items else res.items
                    authSnapState.value = AuthLogSnapshot(
                        items = merged,
                        page = res.page,
                        totalPages = res.totalPages,
                        total = res.total,
                    )
                }
                .onFailure { err ->
                    handleInetFailure(err, PendingInetAction.LoadAuthLogs(page, append))
                }
            loadingFlagsState.value = loadingFlagsState.value.copy(loadingLogs = false, loadingMoreLogs = false)
        }
    }

    /** 无感知认证与报停两个只读页面；各自失败互不影响，失败原因直接提示。 */
internal fun InetViewModel.loadAccountPages() {
        if (accountPagesState.value.loading) return
        viewModelScope.launch {
            accountPagesState.value = accountPagesState.value.copy(loading = true)
            val macAuth = runCatching { repo.loadInetMacAuth() }
            val suspension = runCatching { repo.loadInetSuspension() }
            val firstErr = macAuth.exceptionOrNull() ?: suspension.exceptionOrNull()
            if (firstErr is UpstreamException.InetAuthRequired ||
                firstErr is UpstreamException.InetReauthRequired ||
                firstErr is UpstreamException.InetAutoLoginFailed ||
                firstErr is UpstreamException.SessionExpired
            ) {
                accountPagesState.value = accountPagesState.value.copy(loading = false)
                handleInetFailure(firstErr, PendingInetAction.LoadAccountPages)
                return@launch
            }
            accountPagesState.value = AccountPagesSnapshot(
                macAuth = macAuth.getOrNull(),
                suspension = suspension.getOrNull(),
                loading = false,
            )
            val errMsg = listOfNotNull(
                macAuth.exceptionOrNull()?.let { appString(R.string.ui_inet_view_model_logs_001) + (it.message ?: appString(R.string.ui_inet_view_model_logs_002)) },
                suspension.exceptionOrNull()?.let { appString(R.string.ui_inet_view_model_logs_003) + (it.message ?: appString(R.string.ui_inet_view_model_logs_002)) },
            )
            if (errMsg.isNotEmpty()) {
                errorState.value = errMsg.joinToString("；") to false
            }
        }
    }

internal fun InetViewModel.retryPendingActionOrRefresh() {
        val action = pendingAction ?: PendingInetAction.RefreshAll
        pendingAction = null
        when (action) {
            PendingInetAction.RefreshAll -> refreshAll()
            is PendingInetAction.LoadDetailLogs -> loadDetailLogs(action.page, action.append)
            is PendingInetAction.LoadPayLogs -> loadPayLogs(action.page, action.append)
            is PendingInetAction.LoadAuthLogs -> loadAuthLogs(action.page, action.append)
            PendingInetAction.LoadAccountPages -> loadAccountPages()
        }
    }

internal fun InetViewModel.handleInetFailure(err: Throwable, retryAction: PendingInetAction) {
        when (err) {
            is UpstreamException.InetReauthRequired -> {
                pendingAction = retryAction
                val sms = err.smsPending
                if (sms != null) {
                    currentChallenge = err.challenge
                    clearPendingSmsSecrets()
                    pendingSmsFromQuickReauth = true
                    quickReauthState.value = null
                    loginState.value = loginState.value.copy(
                        submittingLogin = false,
                        smsRequired = sms,
                    )
                } else {
                    quickReauthState.value = QuickReauthState(
                        challenge = err.challenge,
                        savedUsername = err.savedUsername,
                        captchaBitmap = decodeCaptchaOrNull(err.challenge.captchaBytes),
                    )
                }
            }
            is UpstreamException.InetAutoLoginFailed -> {
                pendingAction = null
                quickReauthState.value = null
                forceFullLoginState.value = true
                errorState.value = appString(R.string.ui_inet_view_model_logs_005, err.message ?: appString(R.string.ui_inet_view_model_logs_004)) to false
                startLoginChallenge()
            }
            is UpstreamException.InetAuthRequired -> {
                pendingAction = null
                quickReauthState.value = null
                forceFullLoginState.value = true
                errorState.value = (err.message ?: appString(R.string.ui_inet_view_model_logs_006)) to false
                startLoginChallenge()
            }
            is UpstreamException.SessionExpired -> {
                errorState.value = (err.message ?: appString(R.string.ui_inet_064)) to true
            }
            else -> {
                errorState.value = (err.message ?: appString(R.string.ui_inet_view_model_logs_007)) to false
            }
        }
    }

internal fun InetViewModel.clearPendingSmsSecrets() {
        pendingSmsPassword = null
        pendingSmsRemember = false
        pendingSmsFromQuickReauth = false
    }

internal fun InetViewModel.decodeCaptchaOrNull(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }
