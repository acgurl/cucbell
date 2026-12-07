package com.acgurl.cucbell.update

import android.content.Context
import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.net.UpstreamHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

data class UpdateProgress(val downloadedBytes: Long, val totalBytes: Long)

/**
 * 更新包下载：流式写入应用缓存目录，校验大小与 Release 附带的 SHA-256 后再交付安装。
 */
class UpdateDownloader(
    private val client: OkHttpClient,
) {

    suspend fun download(
        context: Context,
        release: AppRelease,
        onProgress: (UpdateProgress) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { file -> if (file.isFile) file.delete() }
            val target = File(dir, release.apkName)
            val partial = File(dir, "${release.apkName}.part")

            // 校验值文件很小；拿不到时仍继续下载（HTTPS + APK 签名仍是最终防线）。
            val expectedSha = release.sha256Url?.let { url ->
                runCatching { fetchSha256(url) }.getOrNull()
            }

            val request = Request.Builder()
                .url(release.apkUrl)
                .get()
                .header("Accept", "application/octet-stream")
                .build()
            val response = UpstreamHttp.execute(client, request)
            response.use { resp ->
                if (resp.code !in 200..299) {
                    throw UpstreamException.UpstreamFailure("下载安装包失败（HTTP ${resp.code}）")
                }
                val total = resp.body.contentLength().takeIf { it > 0L } ?: release.apkSize
                resp.body.byteStream().use { input ->
                    partial.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        var lastReported = -1L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (lastReported < 0 ||
                                downloaded - lastReported >= 256 * 1024 ||
                                downloaded == total
                            ) {
                                lastReported = downloaded
                                onProgress(UpdateProgress(downloaded, total))
                            }
                        }
                    }
                }
            }

            if (partial.length() <= 0L) {
                throw UpstreamException.UpstreamFailure("安装包下载内容为空")
            }
            if (release.apkSize > 0L && partial.length() != release.apkSize) {
                partial.delete()
                throw UpstreamException.UpstreamFailure("安装包大小不匹配，请重试")
            }
            if (expectedSha != null && !sha256(partial).equals(expectedSha, ignoreCase = true)) {
                partial.delete()
                throw UpstreamException.UpstreamFailure("安装包完整性校验失败，请重试")
            }
            if (target.exists()) target.delete()
            if (!partial.renameTo(target)) {
                partial.delete()
                throw UpstreamException.UpstreamFailure("无法保存安装包")
            }
            onProgress(UpdateProgress(target.length(), target.length()))
            target
        } catch (error: IOException) {
            throw UpstreamException.Transport(error)
        }
    }

    private suspend fun fetchSha256(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "text/plain")
            .build()
        return UpstreamHttp.execute(client, request).use { resp ->
            if (resp.code !in 200..299) return@use null
            Regex("[A-Fa-f0-9]{64}").find(resp.body.string())?.value?.lowercase()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}