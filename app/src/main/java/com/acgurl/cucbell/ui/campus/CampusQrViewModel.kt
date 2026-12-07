package com.acgurl.cucbell.ui.campus

import com.acgurl.cucbell.sync.*

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.IdentityQrInfo
import com.acgurl.cucbell.parsing.IdentityQrNormalizer
import com.acgurl.cucbell.parsing.IdentityQrScene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Base64
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.appString

/**
 * 校园身份二维码（校园码）ViewModel：
 * - 从 [CampusRepository] 瞬时恢复已缓存的用户与场景元数据，实现 0ms 首屏骨架渲染；
 * - 仅在页面处于前台活跃态时按 15 秒有效期自动静默续码，切后台或熄屏后立即停止轮询；
 * - 遇到 CAS 会话过期标记 [CampusQrUiState.sessionExpired] 引导无感续期。
 */
class CampusQrViewModel(application: Application) : AndroidViewModel(application) {

    data class CampusQrUiState(
        val info: IdentityQrInfo? = null,
        val selectedSceneId: String? = null,
        val activeScene: IdentityQrScene? = null,
        val qrBitmap: Bitmap? = null,
        val validTimeSec: Int = DEFAULT_VALID_TIME_SEC,
        val generatedAtMillis: Long? = null,
        val expiresAtMillis: Long? = null,
        val remainingMillis: Long = 0L,
        val isLoading: Boolean = false,
        val isRefreshing: Boolean = false,
        val sessionExpired: Boolean = false,
        val errorMessage: String? = null,
        val cardBalance: Double? = null,
    )

    private val repo = AppGraph.campusRepository

    private val _uiState = MutableStateFlow(
        run {
            val snap = repo.snapshot.value
            val cachedInfo = snap.identityQrInfo
            val defaultScene = cachedInfo?.scenes?.takeIf { it.isNotEmpty() }?.let {
                runCatching { IdentityQrNormalizer.resolveScene(it, null) }.getOrNull()
            }
            CampusQrUiState(
                info = cachedInfo,
                selectedSceneId = defaultScene?.id,
                activeScene = defaultScene,
                cardBalance = snap.cardAccount?.balance,
            )
        },
    )
    val uiState: StateFlow<CampusQrUiState> = _uiState.asStateFlow()

    private var screenActive = false
    private var autoRefreshBlocked = false
    private var requestSeq = 0
    private var loadJob: Job? = null
    private var tickerJob: Job? = null

    init {
        viewModelScope.launch {
            repo.ensureLoaded()
            repo.snapshot.collect { snap ->
                _uiState.update { current ->
                    val mergedInfo = current.info ?: snap.identityQrInfo
                    val mergedScene = current.activeScene ?: mergedInfo?.scenes?.takeIf { it.isNotEmpty() }?.let {
                        runCatching { IdentityQrNormalizer.resolveScene(it, current.selectedSceneId) }.getOrNull()
                    }
                    current.copy(
                        info = mergedInfo,
                        selectedSceneId = current.selectedSceneId ?: mergedScene?.id,
                        activeScene = mergedScene,
                        cardBalance = snap.cardAccount?.balance,
                    )
                }
            }
        }
    }

    fun setScreenActive(active: Boolean) {
        if (screenActive == active) return
        screenActive = active
        if (active) {
            autoRefreshBlocked = false
            startTicker()
            val cur = _uiState.value
            val remaining = computeRemainingMillis(cur.expiresAtMillis)
            _uiState.update { it.copy(remainingMillis = remaining) }
            if (!cur.isLoading && !cur.isRefreshing && (cur.qrBitmap == null || remaining <= AUTO_REFRESH_LEAD_MILLIS)) {
                fetchQrCode(
                    sceneId = cur.selectedSceneId,
                    forcePageRefresh = false,
                    silent = cur.qrBitmap != null,
                )
            }
        } else {
            tickerJob?.cancel()
            tickerJob = null
        }
    }

    fun refresh(forcePageRefresh: Boolean = false) {
        autoRefreshBlocked = false
        val cur = _uiState.value
        fetchQrCode(
            sceneId = cur.selectedSceneId,
            forcePageRefresh = forcePageRefresh,
            silent = cur.qrBitmap != null,
        )
    }

    fun selectScene(sceneId: String) {
        val cur = _uiState.value
        if (cur.selectedSceneId == sceneId && cur.qrBitmap != null) return
        autoRefreshBlocked = false
        val targetScene = cur.info?.scenes?.firstOrNull { it.id == sceneId } ?: cur.activeScene
        _uiState.update {
            it.copy(
                selectedSceneId = sceneId,
                activeScene = targetScene,
                qrBitmap = null,
                generatedAtMillis = null,
                expiresAtMillis = null,
                remainingMillis = 0L,
                errorMessage = null,
                sessionExpired = false,
            )
        }
        fetchQrCode(
            sceneId = sceneId,
            forcePageRefresh = false,
            silent = false,
        )
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (screenActive) {
                delay(TICK_INTERVAL_MILLIS)
                val cur = _uiState.value
                val remaining = computeRemainingMillis(cur.expiresAtMillis)
                if (remaining != cur.remainingMillis) {
                    _uiState.update { it.copy(remainingMillis = remaining) }
                }
                if (
                    screenActive &&
                    cur.qrBitmap != null &&
                    remaining <= AUTO_REFRESH_LEAD_MILLIS &&
                    !cur.isLoading &&
                    !cur.isRefreshing &&
                    !cur.sessionExpired &&
                    !autoRefreshBlocked
                ) {
                    fetchQrCode(
                        sceneId = cur.selectedSceneId,
                        forcePageRefresh = false,
                        silent = true,
                    )
                }
            }
        }
    }

    private fun fetchQrCode(
        sceneId: String?,
        forcePageRefresh: Boolean,
        silent: Boolean,
    ) {
        val seq = ++requestSeq
        loadJob?.cancel()
        _uiState.update { current ->
            current.copy(
                isLoading = !silent || current.qrBitmap == null,
                isRefreshing = silent && current.qrBitmap != null,
                errorMessage = if (silent) current.errorMessage else null,
                sessionExpired = false,
            )
        }

        loadJob = viewModelScope.launch {
            try {
                val qrCode = repo.loadCampusQrCode(
                    sceneId = sceneId,
                    forcePageRefresh = forcePageRefresh,
                )
                val bitmap = withContext(Dispatchers.Default) {
                    decodeQrBitmap(qrCode.photo.base64)
                } ?: throw UpstreamException.UpstreamFailure(appString(R.string.ui_campus_qr_021))

                if (seq != requestSeq) return@launch
                autoRefreshBlocked = false
                val remaining = computeRemainingMillis(qrCode.expiresAtMillis)
                _uiState.update { current ->
                    current.copy(
                        info = qrCode.info,
                        selectedSceneId = qrCode.scene.id ?: current.selectedSceneId,
                        activeScene = qrCode.scene,
                        qrBitmap = bitmap,
                        validTimeSec = qrCode.photo.validTimeSec,
                        generatedAtMillis = qrCode.generatedAtMillis,
                        expiresAtMillis = qrCode.expiresAtMillis,
                        remainingMillis = remaining,
                        isLoading = false,
                        isRefreshing = false,
                        sessionExpired = false,
                        errorMessage = null,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Throwable) {
                if (seq != requestSeq) return@launch
                autoRefreshBlocked = true
                val expired = err is UpstreamException.SessionExpired
                _uiState.update { current ->
                    current.copy(
                        isLoading = false,
                        isRefreshing = false,
                        sessionExpired = expired,
                        errorMessage = if (expired) null else (err.message ?: appString(R.string.ui_campus_qr_022)),
                    )
                }
            }
        }
    }

    private fun decodeQrBitmap(base64: String): Bitmap? = runCatching {
        val bytes = Base64.getDecoder().decode(base64)
        // 保留 ARGB_8888：校园码可能带透明通道，降采样会破坏扫码识别率
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()

    private fun computeRemainingMillis(expiresAtMillis: Long?): Long {
        val expires = expiresAtMillis ?: return 0L
        return (expires - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    override fun onCleared() {
        tickerJob?.cancel()
        loadJob?.cancel()
    }

    companion object {
        private const val DEFAULT_VALID_TIME_SEC = 15
        // 界面只显示到秒，250ms 的节拍会造成 4 次/秒的整页重组
        private const val TICK_INTERVAL_MILLIS = 1_000L
        private const val AUTO_REFRESH_LEAD_MILLIS = 1_500L
    }
}
