package com.acgurl.cucbell.update

import com.acgurl.cucbell.net.UpstreamException
import com.acgurl.cucbell.net.UpstreamHttp
import com.acgurl.cucbell.net.asTransport
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** 一次可用的正式版本（已确认比本机版本新，并已定位到 APK 资产）。 */
data class AppRelease(
    val tagName: String,
    val version: String,
    val title: String,
    val notes: String,
    val pageUrl: String,
    val apkName: String,
    val apkUrl: String,
    val apkSize: Long,
    val sha256Url: String?,
    val publishedAt: String?,
)

/**
 * 应用内更新检查：直连 GitHub Releases API 获取最新正式版本。
 * 仅在用户主动点击「检查更新」时调用；不经过任何中转服务器。
 */
class UpdateClient(
    private val client: OkHttpClient,
    private val releaseApiUrl: String = DEFAULT_RELEASE_API_URL,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * 返回比 [currentVersion] 更新的正式版本；已是最新、无发布或仅有预发布时返回 null。
     */
    suspend fun checkForUpdate(currentVersion: String): AppRelease? {
        val request = Request.Builder()
            .url(releaseApiUrl)
            .get()
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        return response.use { resp ->
            // 404：仓库尚无可用的 Release
            if (resp.code == 404) return@use null
            if (resp.code == 403 || resp.code == 429) {
                throw UpstreamException.UpstreamFailure("GitHub 接口请求受限，请稍后再试")
            }
            if (resp.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("检查更新失败（HTTP ${resp.code}）")
            }
            val text = asTransport { resp.body.string() }
            val release = runCatching { json.decodeFromString<GitHubRelease>(text) }
                .getOrElse { throw UpstreamException.UpstreamFailure("发布信息解析失败") }
            if (release.draft || release.prerelease) return@use null

            val version = AppVersion.normalize(release.tagName)
            if (version.isBlank() || !AppVersion.isNewer(version, currentVersion)) return@use null

            // 优先精确匹配 CD 产物；再排除 debug 签名包，最后才接受任意 APK。
            val apkAsset = release.assets.firstOrNull { it.name == "cucbell-$version.apk" }
                ?: release.assets.firstOrNull {
                    it.name.endsWith(".apk", ignoreCase = true) && !it.name.contains("-debugsigned")
                }
                ?: release.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
                ?: throw UpstreamException.UpstreamFailure("该版本未提供 APK 安装包")
            if (apkAsset.browserDownloadUrl.isBlank()) {
                throw UpstreamException.UpstreamFailure("该版本安装包下载地址为空")
            }
            val shaAsset = release.assets.firstOrNull {
                it.name == "${apkAsset.name}.sha256" && it.browserDownloadUrl.isNotBlank()
            }

            AppRelease(
                tagName = release.tagName,
                version = version,
                title = release.name.ifBlank { release.tagName },
                notes = release.body.orEmpty(),
                pageUrl = release.htmlUrl.orEmpty(),
                apkName = apkAsset.name.substringAfterLast('/'),
                apkUrl = apkAsset.browserDownloadUrl,
                apkSize = apkAsset.size,
                sha256Url = shaAsset?.browserDownloadUrl,
                publishedAt = release.publishedAt,
            )
        }
    }

    companion object {
        const val DEFAULT_RELEASE_API_URL =
            "https://api.github.com/repos/acgurl/cucbell/releases/latest"
    }
}

@Serializable
private data class GitHubRelease(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAsset> = emptyList(),
)

@Serializable
private data class GitHubAsset(
    val name: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L,
)