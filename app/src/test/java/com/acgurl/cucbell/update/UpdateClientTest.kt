package com.acgurl.cucbell.update

import com.acgurl.cucbell.net.UpstreamException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 应用内更新：版本比较与 GitHub Release 解析。 */
class UpdateClientTest {

    private lateinit var server: MockWebServer
    private lateinit var updateClient: UpdateClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        updateClient = UpdateClient(
            client = OkHttpClient(),
            releaseApiUrl = server.url("/releases/latest").toString(),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `compares dotted versions numerically`() {
        assertTrue(AppVersion.isNewer("1.6.10", "1.6.6"))
        assertTrue(AppVersion.isNewer("v1.7.0", "1.6.6"))
        assertTrue(AppVersion.isNewer("2.0", "1.99.99"))
        assertFalse(AppVersion.isNewer("1.6.6", "1.6.6"))
        assertFalse(AppVersion.isNewer("1.6.5", "1.6.6"))
        assertEquals(0, AppVersion.compare("v1.6.6", "1.6.6"))
    }

    @Test
    fun `returns newer release with apk and checksum assets`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "tag_name": "v1.7.0",
                      "name": "轻传（CUC Lite） v1.7.0",
                      "body": "- 新增应用内更新",
                      "html_url": "https://github.com/acgurl/cucbell/releases/tag/v1.7.0",
                      "published_at": "2026-12-10T08:00:00Z",
                      "draft": false,
                      "prerelease": false,
                      "assets": [
                        {
                          "name": "cucbell-1.7.0.apk",
                          "browser_download_url": "https://example.com/cucbell-1.7.0.apk",
                          "size": 12345678
                        },
                        {
                          "name": "cucbell-1.7.0.apk.sha256",
                          "browser_download_url": "https://example.com/cucbell-1.7.0.apk.sha256",
                          "size": 96
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
        )

        val release = updateClient.checkForUpdate("1.6.6")

        assertNotNull(release)
        assertEquals("1.7.0", release!!.version)
        assertEquals("cucbell-1.7.0.apk", release.apkName)
        assertEquals("https://example.com/cucbell-1.7.0.apk", release.apkUrl)
        assertEquals("https://example.com/cucbell-1.7.0.apk.sha256", release.sha256Url)
        assertEquals(12345678L, release.apkSize)
        assertEquals("- 新增应用内更新", release.notes)
    }

    @Test
    fun `returns null when latest is not newer`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody(releaseJson(tag = "v1.6.6", version = "1.6.6")),
        )

        assertNull(updateClient.checkForUpdate("1.6.6"))
    }

    @Test
    fun `returns null when repository has no release`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))

        assertNull(updateClient.checkForUpdate("1.6.6"))
    }

    @Test
    fun `prefers exact cd artifact and ignores debug signed apk`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody(
                    releaseJson(
                        tag = "v1.7.0",
                        version = "1.7.0",
                        extraApk = """
                            {
                              "name": "cucbell-1.7.0-debugsigned.apk",
                              "browser_download_url": "https://example.com/debug.apk",
                              "size": 1
                            },
                        """,
                    ),
                ),
        )

        val release = updateClient.checkForUpdate("1.6.6")

        assertEquals("cucbell-1.7.0.apk", release?.apkName)
    }

    @Test(expected = UpstreamException.UpstreamFailure::class)
    fun `rejects release without apk asset`() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "tag_name": "v1.7.0",
                      "name": "v1.7.0",
                      "draft": false,
                      "prerelease": false,
                      "assets": []
                    }
                    """.trimIndent(),
                ),
        )

        updateClient.checkForUpdate("1.6.6")
    }

    @Test
    fun `reports rate limit clearly`() = runTest {
        server.enqueue(MockResponse().setResponseCode(403))

        val error = runCatching { updateClient.checkForUpdate("1.6.6") }.exceptionOrNull()

        assertTrue(error is UpstreamException.UpstreamFailure)
        assertTrue(error?.message?.contains("受限") == true)
    }

    private fun releaseJson(
        tag: String,
        version: String,
        extraApk: String = "",
    ): String =
        """
        {
          "tag_name": "$tag",
          "name": "$tag",
          "draft": false,
          "prerelease": false,
          "assets": [
            $extraApk
            {
              "name": "cucbell-$version.apk",
              "browser_download_url": "https://example.com/cucbell-$version.apk",
              "size": 1024
            },
            {
              "name": "cucbell-$version.apk.sha256",
              "browser_download_url": "https://example.com/cucbell-$version.apk.sha256",
              "size": 96
            }
          ]
        }
        """.trimIndent()
}