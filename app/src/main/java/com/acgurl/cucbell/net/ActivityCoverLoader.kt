package com.acgurl.cucbell.net

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.LruCache
import com.acgurl.cucbell.util.catchingNonCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

/**
 * 校园活动封面加载器。
 *
 * 封面是 `apps.cuc.edu.cn/media/files/...` 下的公开静态资源，不需要 JWT；
 * 为避免把会话 Cookie 发给图片请求，这里使用不带 Cookie 的独立客户端。
 * 只放行 `*.cuc.edu.cn` 下的 `/media/` HTTPS 地址，并限制单图 5MB。
 */
object ActivityCoverLoader {

    private const val MAX_BYTES = 12 * 1024 * 1024
    private const val DEFAULT_TARGET_WIDTH_PX = 720
    private const val DISK_CACHE_BYTES = 64L * 1024 * 1024

    @Volatile
    private var diskCacheDir: File? = null

    /** 上游媒体响应带 7 天 Cache-Control，交给 OkHttp 磁盘缓存避免冷启动重复拉大图。 */
    fun initialize(context: Context) {
        if (diskCacheDir != null) return
        synchronized(this) {
            if (diskCacheDir != null) return
            diskCacheDir = File(context.applicationContext.cacheDir, "activity_covers").apply { mkdirs() }
        }
    }

    private val client by lazy {
        val builder = UpstreamHttp.newClient(CookieJar.NO_COOKIES, followRedirects = true)
            .newBuilder()
        diskCacheDir?.let { dir ->
            runCatching { builder.cache(Cache(dir, DISK_CACHE_BYTES)) }
        }
        builder.build()
    }

    private val cache = object : LruCache<String, Bitmap>(maxCacheKb()) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    /** 上游封面原图可达 10MB，限制并发下载，避免一次进场同时拉多张大图。 */
    private val downloadSemaphore = Semaphore(2)

    fun cached(url: String?): Bitmap? = url?.takeIf { it.isNotBlank() }?.let(cache::get)

    suspend fun load(
        url: String?,
        targetWidthPx: Int = DEFAULT_TARGET_WIDTH_PX,
    ): Bitmap? {
        val clean = url?.trim()?.takeIf { isAllowedActivityCoverUrl(it) } ?: return null
        cached(clean)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bytes = catchingNonCancellation {
                downloadSemaphore.withPermit { download(clean) }
            }.getOrNull() ?: return@withContext null
            val bitmap = runCatching { decodeSampled(bytes, targetWidthPx) }.getOrNull()
                ?: return@withContext null
            cache.put(clean, bitmap)
            bitmap
        }
    }

    private suspend fun download(url: String): ByteArray? {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "image/*")
            .build()
        val response = UpstreamHttp.execute(client, request)
        response.use {
            if (it.code !in 200..299) return null
            val stream = it.body.byteStream()
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_BYTES) return null
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        }
    }

    private fun decodeSampled(bytes: ByteArray, targetWidthPx: Int): Bitmap {
        val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val width = info.size.width
            if (width > targetWidthPx && width > 0) {
                val scale = targetWidthPx.toFloat() / width
                decoder.setTargetSize(
                    targetWidthPx,
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun maxCacheKb(): Int {
        val eighth = (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()
        return eighth.coerceIn(8 * 1024, 32 * 1024)
    }
}

/** 只允许学校域名下的 `/media/` 封面，避免上游返回任意外链。 */
internal fun isAllowedActivityCoverUrl(url: String?): Boolean {
    val parsed = url?.trim()?.toHttpUrlOrNull() ?: return false
    if (parsed.scheme != "https") return false
    val host = parsed.host.lowercase()
    if (host != "cuc.edu.cn" && !host.endsWith(".cuc.edu.cn")) return false
    return parsed.encodedPath.startsWith("/media/")
}
