package com.acgurl.cucbell.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.SessionGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 启动判定（设计 §4.1 步骤 1 v2.0）：
 * - 无 CASTGC/TGC → 进登录页；
 * - 探测 ALIVE → 进主界面；
 * - 探测 NETWORK_ERROR（离线）但本地仍有 SSO Cookie → 进主界面展示 Room 离线缓存；
 * - 探测 EXPIRED → 进登录页（自动走续期/重登）。
 */
class BootViewModel(application: Application) : AndroidViewModel(application) {

    sealed interface Decision {
        data object Loading : Decision
        data object NeedLogin : Decision
        data object LoggedIn : Decision
    }

    private val _decision = MutableStateFlow<Decision>(Decision.Loading)
    val decision: StateFlow<Decision> = _decision.asStateFlow()

    init {
        viewModelScope.launch {
            val store = AppGraph.cookieStore
            store.ensureLoaded()
            if (!store.hasSsoToken()) {
                _decision.value = Decision.NeedLogin
                return@launch
            }
            // 启动页只等 2.5s：探测超时按网络异常处理，先进首页用缓存，避免弱网下转圈 20s。
            val result = withTimeoutOrNull(PROBE_TIMEOUT_MILLIS) { AppGraph.sessionGuard.probe() }
                ?: SessionGuard.ProbeResult.NETWORK_ERROR
            _decision.value = when (result) {
                SessionGuard.ProbeResult.ALIVE,
                SessionGuard.ProbeResult.NETWORK_ERROR,
                -> Decision.LoggedIn
                SessionGuard.ProbeResult.EXPIRED -> Decision.NeedLogin
            }
        }
    }

    companion object {
        private const val PROBE_TIMEOUT_MILLIS = 2_500L
    }
}
