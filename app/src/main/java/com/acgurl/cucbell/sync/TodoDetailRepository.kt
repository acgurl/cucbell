package com.acgurl.cucbell.sync

import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.LmsClient
import com.acgurl.cucbell.parsing.TodoDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 畅课待办详情按需加载与内存缓存：
 * 列表页仅用 /api/todos 落库字段，点击具体待办后再拉取 /api/activities/{id} 详情与附件，
 * 避免全量同步时产生 N+1 网络请求。
 */
class TodoDetailRepository(
    private val cookieStore: CookieStore,
    private val lmsClient: LmsClient,
) {
    private val cache = ConcurrentHashMap<Long, TodoDetail>()

    fun cached(todoId: Long): TodoDetail? = cache[todoId]

    suspend fun loadDetail(todo: TodoEntity, forceRefresh: Boolean = false): TodoDetail =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                cache[todo.id]?.let { return@withContext it }
            }
            cookieStore.ensureLoaded()
            try {
                val detail = lmsClient.todoDetail(
                    todoId = todo.id,
                    courseId = todo.courseId,
                    type = todo.type,
                )
                cache[todo.id] = detail
                detail
            } finally {
                runCatching { cookieStore.flush() }
            }
        }

    suspend fun resolveUploadUrl(uploadId: Long): String = withContext(Dispatchers.IO) {
        cookieStore.ensureLoaded()
        try {
            lmsClient.resolveUploadDownloadUrl(uploadId)
        } finally {
            runCatching { cookieStore.flush() }
        }
    }

    fun webUrl(todo: TodoEntity): String = lmsClient.activityWebUrl(todo.courseId, todo.id)

    fun clearCache() {
        cache.clear()
    }
}
