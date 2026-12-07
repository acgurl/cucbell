package com.acgurl.cucbell.ui.campus

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import com.acgurl.cucbell.R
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

enum class InetTab(@StringRes val labelRes: Int) {
    OVERVIEW(R.string.inet_tab_overview),
    DETAIL_LOGS(R.string.inet_tab_detail_logs),
    AUTH_LOGS(R.string.inet_tab_auth_logs),
    PAY_LOGS(R.string.inet_tab_pay_logs),
}

data class QuickReauthState(
    val challenge: InetClient.InetLoginChallenge,
    val savedUsername: String,
    val captchaBitmap: Bitmap?,
    val loadingCaptcha: Boolean = false,
    val submitting: Boolean = false,
    val errorMessage: String? = null,
)

data class InetUiState(
    val loggedIn: Boolean = false,
    val hasSavedCredentials: Boolean = false,
    val savedUsername: String? = null,
    val defaultUsername: String = "",
    val home: InetHomeData? = null,
    val center: InetCenterData? = null,
    val packages: InetPackagesSummary? = null,
    val updatedAt: Long? = null,
    val activeTab: InetTab = InetTab.OVERVIEW,
    val detailLogs: List<InetDetailLogItem> = emptyList(),
    val detailPage: Int = 1,
    val detailTotalPages: Int = 0,
    val detailTotal: Int = 0,
    val payLogs: List<InetPayLogItem> = emptyList(),
    val payPage: Int = 1,
    val payTotalPages: Int = 0,
    val payTotal: Int = 0,
    val authLogs: List<InetAuthLogItem> = emptyList(),
    val authPage: Int = 1,
    val authTotalPages: Int = 0,
    val authTotal: Int = 0,
    val macAuth: InetMacAuthData? = null,
    val suspension: InetSuspensionData? = null,
    val loadingAccount: Boolean = false,
    val refreshing: Boolean = false,
    val loadingLogs: Boolean = false,
    val loadingMoreLogs: Boolean = false,
    val loadingChallenge: Boolean = false,
    val submittingLogin: Boolean = false,
    val challengeCaptchaRequired: Boolean = true,
    val forceFullLogin: Boolean = false,
    val captchaBitmap: Bitmap? = null,
    val smsRequired: InetClient.InetLoginOutcome.SmsRequired? = null,
    val quickReauth: QuickReauthState? = null,
    val errorMessage: String? = null,
    val casNeedsRenew: Boolean = false,
)
internal sealed interface PendingInetAction {
    data object RefreshAll : PendingInetAction
    data class LoadDetailLogs(val page: Int, val append: Boolean) : PendingInetAction
    data class LoadPayLogs(val page: Int, val append: Boolean) : PendingInetAction
    data class LoadAuthLogs(val page: Int, val append: Boolean) : PendingInetAction
    data object LoadAccountPages : PendingInetAction
}
internal data class DetailLogSnapshot(
    val items: List<InetDetailLogItem> = emptyList(),
    val page: Int = 1,
    val totalPages: Int = 0,
    val total: Int = 0,
)

internal data class PayLogSnapshot(
    val items: List<InetPayLogItem> = emptyList(),
    val page: Int = 1,
    val totalPages: Int = 0,
    val total: Int = 0,
)

internal data class AuthLogSnapshot(
    val items: List<InetAuthLogItem> = emptyList(),
    val page: Int = 1,
    val totalPages: Int = 0,
    val total: Int = 0,
)

internal data class AccountPagesSnapshot(
    val macAuth: InetMacAuthData? = null,
    val suspension: InetSuspensionData? = null,
    val loading: Boolean = false,
)

internal data class LoadingFlags(
    val refreshing: Boolean = false,
    val loadingLogs: Boolean = false,
    val loadingMoreLogs: Boolean = false,
)

internal data class LoginRuntimeState(
    val loadingChallenge: Boolean = false,
    val submittingLogin: Boolean = false,
    val challengeCaptchaRequired: Boolean = true,
    val captchaBitmap: Bitmap? = null,
    val smsRequired: InetClient.InetLoginOutcome.SmsRequired? = null,
)

internal data class LogsCombined(
    val tab: InetTab,
    val detail: DetailLogSnapshot,
    val pay: PayLogSnapshot,
    val auth: AuthLogSnapshot,
    val accountPages: AccountPagesSnapshot,
    val flags: LoadingFlags,
)

internal data class AuthUiBundle(
    val credSaved: com.acgurl.cucbell.net.InetCredentialStore.SavedState,
    val login: LoginRuntimeState,
    val quickReauth: QuickReauthState?,
    val forceFullLogin: Boolean,
    val err: Pair<String?, Boolean>,
)
