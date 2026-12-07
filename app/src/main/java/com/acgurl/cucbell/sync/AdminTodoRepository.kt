package com.acgurl.cucbell.sync

import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.PortalClient
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.parsing.PortalAdminTodo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 融合门户行政待办（i.cuc `CUS_CARD_CUC_TODOTASK`）内存仓库。
 *
 * 行政待办只有创建时间与状态、没有截止时间，因此**不进入** Room 待办表与提醒档位链路，
 * 作为待办页顶部的独立只读分区展示；刷新失败保留上一次成功结果（设计 §10 单源降级）。
 */
class AdminTodoRepository(
    private val cookieStore: CookieStore,
    private val portalClient: PortalClient,
) {

    data class Snapshot(
        val items: List<PortalAdminTodo> = emptyList(),
        val updatedAt: Long = 0L,
        val error: String? = null,
        val sessionExpired: Boolean = false,
    )

    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    private val refreshMutex = Mutex()

    suspend fun refreshIfStale(
        force: Boolean = false,
        staleThresholdMillis: Long = DEFAULT_STALE_THRESHOLD_MILLIS,
    ): Snapshot {
        val current = _snapshot.value
        val now = System.currentTimeMillis()
        if (!force && current.updatedAt > 0L && now - current.updatedAt < staleThresholdMillis) {
            return current
        }
        return refresh()
    }

    suspend fun refresh(): Snapshot = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            cookieStore.ensureLoaded()
            try {
                val items = portalClient.adminTodos()
                val next = Snapshot(
                    items = items,
                    updatedAt = System.currentTimeMillis(),
                    error = null,
                    sessionExpired = false,
                )
                _snapshot.value = next
                next
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Throwable) {
                // 保留上一次成功结果，仅标记本次错误与会话失效，供 UI 提示
                val next = _snapshot.value.copy(
                    error = err.message?.takeIf { it.isNotBlank() } ?: "门户待办刷新失败",
                    sessionExpired = err is UpstreamException.SessionExpired,
                )
                _snapshot.value = next
                next
            } finally {
                cookieStore.flushSafely()
            }
        }
    }

    fun clear() {
        _snapshot.value = Snapshot()
    }

    companion object {
        const val DEFAULT_STALE_THRESHOLD_MILLIS: Long = 30 * 60 * 1000L
    }
}