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
            val result = AppGraph.sessionGuard.probe()
            _decision.value = when (result) {
                SessionGuard.ProbeResult.ALIVE,
                SessionGuard.ProbeResult.NETWORK_ERROR,
                -> Decision.LoggedIn
                SessionGuard.ProbeResult.EXPIRED -> Decision.NeedLogin
            }
        }
    }
}
