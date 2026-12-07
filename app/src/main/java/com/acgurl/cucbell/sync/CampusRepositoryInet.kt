package com.acgurl.cucbell.sync

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.acgurl.cucbell.net.CardClient
import com.acgurl.cucbell.net.ClassroomClient
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.IdentityQrCodeClient
import com.acgurl.cucbell.net.InetClient
import com.acgurl.cucbell.net.InetCredentialStore
import com.acgurl.cucbell.net.LibraryClient
import com.acgurl.cucbell.net.LibrarySeatClient
import com.acgurl.cucbell.net.MessageClient
import com.acgurl.cucbell.net.PortalClient
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.CardAccount
import com.acgurl.cucbell.parsing.CardBills
import com.acgurl.cucbell.parsing.CardTradeType
import com.acgurl.cucbell.parsing.CardTransaction
import com.acgurl.cucbell.parsing.CardTransactionPage
import com.acgurl.cucbell.parsing.ClassroomBuilding
import com.acgurl.cucbell.parsing.ClassroomCalendar
import com.acgurl.cucbell.parsing.IdentityQrCode
import com.acgurl.cucbell.parsing.IdentityQrInfo
import com.acgurl.cucbell.parsing.InetAuthLogPage
import com.acgurl.cucbell.parsing.InetCenterData
import com.acgurl.cucbell.parsing.InetDetailLogPage
import com.acgurl.cucbell.parsing.InetHomeData
import com.acgurl.cucbell.parsing.InetMacAuthData
import com.acgurl.cucbell.parsing.InetPackagesSummary
import com.acgurl.cucbell.parsing.InetPayLogPage
import com.acgurl.cucbell.parsing.InetSuspensionData
import com.acgurl.cucbell.parsing.LibraryDatabase
import com.acgurl.cucbell.parsing.LibraryDatabaseDetail
import com.acgurl.cucbell.parsing.LibraryNewsPage
import com.acgurl.cucbell.parsing.LibraryOverview
import com.acgurl.cucbell.parsing.LibrarySeatRecords
import com.acgurl.cucbell.parsing.MessageApp
import com.acgurl.cucbell.parsing.MessageDetail
import com.acgurl.cucbell.parsing.MessagePage
import com.acgurl.cucbell.parsing.NoticeColumn
import com.acgurl.cucbell.parsing.NoticeDetail
import com.acgurl.cucbell.parsing.NoticeItem
import com.acgurl.cucbell.parsing.NoticePage
import com.acgurl.cucbell.util.catchingNonCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

suspend fun CampusRepository.refreshInet(): InetHomeData = withContext(Dispatchers.IO) {
    ensureLoaded()
    cookieStore.ensureLoaded()
    try {
        refreshInetInternal(allowAutoLogin = true)
    } finally {
        cookieStore.flushSafely()
    }
}


private suspend fun <T> CampusRepository.executeInetWithAutoRefresh(
    allowAutoLogin: Boolean = true,
    block: suspend () -> T,
): T {
    val genBefore = inetAuthGeneration
    return try {
        block()
    } catch (err: UpstreamException.InetAuthRequired) {
        if (!allowAutoLogin) {
            updateSnapshot { it.copy(inetLoggedIn = false) }
            throw err
        }
        val creds = inetCredentialStore.load()
        if (creds == null) {
            updateSnapshot { it.copy(inetLoggedIn = false) }
            throw err
        }

        inetReauthMutex.withLock {
            if (inetAuthGeneration == genBefore) {
                val outcome = try {
                    inetClient.tryAutoLogin(creds.username, creds.password)
                } catch (e: UpstreamException.SessionExpired) {
                    updateSnapshot { it.copy(casNeedsRenew = true) }
                    throw e
                } catch (e: UpstreamException.UpstreamFailure) {
                    updateSnapshot { it.copy(inetLoggedIn = false) }
                    throw UpstreamException.InetAutoLoginFailed(
                        e.message ?: "自动续期失败，请重新登录",
                    )
                }
                when (outcome) {
                    is InetClient.AutoLoginResult.Success -> {
                        inetAuthGeneration++
                        cookieStore.flushSafely()
                    }
                    is InetClient.AutoLoginResult.CaptchaRequired -> {
                        updateSnapshot { it.copy(inetLoggedIn = false) }
                        throw UpstreamException.InetReauthRequired(
                            challenge = outcome.challenge,
                            savedUsername = creds.username,
                            smsPending = null,
                            message = outcome.message ?: "校园网会话已过期，请输入图形验证码快速续期",
                        )
                    }
                    is InetClient.AutoLoginResult.SmsRequired -> {
                        updateSnapshot { it.copy(inetLoggedIn = false) }
                        throw UpstreamException.InetReauthRequired(
                            challenge = outcome.challenge,
                            savedUsername = creds.username,
                            smsPending = outcome.pending,
                            message = outcome.pending.message,
                        )
                    }
                }
            }
        }

        try {
            block()
        } catch (retryErr: UpstreamException.InetAuthRequired) {
            updateSnapshot { it.copy(inetLoggedIn = false) }
            throw retryErr
        }
    } catch (err: UpstreamException.SessionExpired) {
        updateSnapshot { it.copy(casNeedsRenew = true) }
        throw err
    }
}


internal suspend fun CampusRepository.refreshInetInternal(allowAutoLogin: Boolean = true): InetHomeData {
    return executeInetWithAutoRefresh(allowAutoLogin = allowAutoLogin) {
        val home = inetClient.home()
        val center = runCatching { inetClient.center() }
            .onFailure {
                if (it is CancellationException) throw it
                if (it is UpstreamException.SessionExpired || it is UpstreamException.InetAuthRequired) {
                    throw it
                }
            }
            .getOrNull()
        val packages = runCatching { inetClient.packages() }
            .onFailure {
                if (it is CancellationException) throw it
                if (it is UpstreamException.SessionExpired || it is UpstreamException.InetAuthRequired) {
                    throw it
                }
            }
            .getOrNull()
        val now = System.currentTimeMillis()
        updateSnapshot { current ->
            current.copy(
                inetLoggedIn = true,
                inetHome = home,
                inetCenter = center ?: current.inetCenter,
                inetPackages = packages ?: current.inetPackages,
                inetUpdatedAt = now,
            )
        }
        home
    }
}


suspend fun CampusRepository.startInetLoginChallenge(): InetClient.InetLoginChallenge =
    withContext(Dispatchers.IO) {
        cookieStore.ensureLoaded()
        try {
            inetClient.startLoginChallenge()
        } catch (err: UpstreamException.SessionExpired) {
            updateSnapshot { it.copy(casNeedsRenew = true) }
            throw err
        } finally {
            cookieStore.flushSafely()
        }
    }


suspend fun CampusRepository.refreshInetCaptcha(challenge: InetClient.InetLoginChallenge): ByteArray =
    withContext(Dispatchers.IO) {
        cookieStore.ensureLoaded()
        inetClient.refreshCaptcha(challenge)
    }


suspend fun CampusRepository.submitInetCredentials(
    challenge: InetClient.InetLoginChallenge,
    username: String,
    password: String,
    verifyCode: String,
    rememberPassword: Boolean = true,
): InetClient.InetLoginOutcome = withContext(Dispatchers.IO) {
    ensureLoaded()
    cookieStore.ensureLoaded()
    try {
        val outcome = inetClient.submitCredentials(challenge, username, password, verifyCode)
        if (outcome is InetClient.InetLoginOutcome.Success) {
            inetAuthGeneration++
            if (rememberPassword) {
                inetCredentialStore.save(username, password)
            } else {
                inetCredentialStore.clear()
            }
            refreshInetInternal(allowAutoLogin = false)
        }
        outcome
    } finally {
        cookieStore.flushSafely()
    }
}


suspend fun CampusRepository.submitInetSms(
    challenge: InetClient.InetLoginChallenge,
    pending: InetClient.InetLoginOutcome.SmsRequired,
    smsCode: String,
    passwordToRemember: String? = null,
    savePolicy: CampusRepository.InetCredentialSavePolicy = CampusRepository.InetCredentialSavePolicy.KEEP_EXISTING,
    refreshAfterLogin: Boolean = true,
) = withContext(Dispatchers.IO) {
    ensureLoaded()
    cookieStore.ensureLoaded()
    try {
        inetClient.submitSmsCode(challenge, pending, smsCode)
        inetAuthGeneration++
        when (savePolicy) {
            CampusRepository.InetCredentialSavePolicy.SAVE -> if (!passwordToRemember.isNullOrEmpty()) {
                inetCredentialStore.save(pending.username, passwordToRemember)
            }
            CampusRepository.InetCredentialSavePolicy.CLEAR -> inetCredentialStore.clear()
            CampusRepository.InetCredentialSavePolicy.KEEP_EXISTING -> Unit
        }
        if (refreshAfterLogin) {
            refreshInetInternal(allowAutoLogin = false)
        } else {
            updateSnapshot { it.copy(inetLoggedIn = true) }
        }
    } finally {
        cookieStore.flushSafely()
    }
}


suspend fun CampusRepository.submitInetQuickReauth(
    challenge: InetClient.InetLoginChallenge,
    verifyCode: String,
): InetClient.InetLoginOutcome = withContext(Dispatchers.IO) {
    ensureLoaded()
    cookieStore.ensureLoaded()
    val creds = inetCredentialStore.load()
        ?: throw UpstreamException.InetAuthRequired("未找到已保存的校园网密码，请重新登录")
    try {
        val outcome = inetClient.submitCredentials(
            challenge = challenge,
            username = creds.username,
            password = creds.password,
            verifyCode = verifyCode,
        )
        if (outcome is InetClient.InetLoginOutcome.Success) {
            inetAuthGeneration++
            cookieStore.flushSafely()
            updateSnapshot { it.copy(inetLoggedIn = true) }
        }
        outcome
    } catch (err: UpstreamException.SessionExpired) {
        updateSnapshot { it.copy(casNeedsRenew = true) }
        throw err
    } finally {
        cookieStore.flushSafely()
    }
}


suspend fun CampusRepository.onInetWebLoginSuccess(): InetHomeData = withContext(Dispatchers.IO) {
    ensureLoaded()
    cookieStore.ensureLoaded()
    try {
        inetAuthGeneration++
        refreshInetInternal(allowAutoLogin = false)
    } finally {
        cookieStore.flushSafely()
    }
}


suspend fun CampusRepository.logoutInet() = withContext(Dispatchers.IO) {
    cookieStore.ensureLoaded()
    cookieStore.clearDomain(CampusRepository.INET_HOST)
    cookieStore.flushSafely()
    inetCredentialStore.clear()
    inetAuthGeneration++
    updateSnapshot { current ->
        current.copy(
            inetLoggedIn = false,
            inetHome = null,
            inetCenter = null,
            inetPackages = null,
            inetUpdatedAt = null,
        )
    }
}


suspend fun CampusRepository.loadInetDetailLogs(page: Int = 1, pageSize: Int = 15): InetDetailLogPage =
    withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            executeInetWithAutoRefresh(allowAutoLogin = true) {
                inetClient.detailLogs(page = page, pageSize = pageSize)
            }
        } finally {
            cookieStore.flushSafely()
        }
    }


suspend fun CampusRepository.loadInetPayLogs(
    page: Int = 1,
    pageSize: Int = 15,
    recordType: String? = null,
): InetPayLogPage = withContext(Dispatchers.IO) {
    ensureLoaded()
    cookieStore.ensureLoaded()
    try {
        executeInetWithAutoRefresh(allowAutoLogin = true) {
            inetClient.payLogs(page = page, pageSize = pageSize, recordType = recordType)
        }
    } finally {
        cookieStore.flushSafely()
    }
}


suspend fun CampusRepository.loadInetAuthLogs(page: Int = 1, pageSize: Int = 15): InetAuthLogPage =
    withContext(Dispatchers.IO) {
        ensureLoaded()
        cookieStore.ensureLoaded()
        try {
            executeInetWithAutoRefresh(allowAutoLogin = true) {
                inetClient.authLogs(page = page, pageSize = pageSize)
            }
        } finally {
            cookieStore.flushSafely()
        }
    }


suspend fun CampusRepository.loadInetMacAuth(): InetMacAuthData = withContext(Dispatchers.IO) {
    ensureLoaded()
    cookieStore.ensureLoaded()
    try {
        executeInetWithAutoRefresh(allowAutoLogin = true) {
            inetClient.macAuth()
        }
    } finally {
        cookieStore.flushSafely()
    }
}


suspend fun CampusRepository.loadInetSuspension(): InetSuspensionData = withContext(Dispatchers.IO) {
    ensureLoaded()
    cookieStore.ensureLoaded()
    try {
        executeInetWithAutoRefresh(allowAutoLogin = true) {
            inetClient.suspension()
        }
    } finally {
        cookieStore.flushSafely()
    }
}

// ---- 校园公告 ----

