package com.acgurl.cucbell.net

import com.acgurl.cucbell.parsing.LibraryDatabase
import com.acgurl.cucbell.parsing.LibraryDatabaseDetail
import com.acgurl.cucbell.parsing.LibraryNewsPage
import com.acgurl.cucbell.parsing.LibraryNormalizer
import com.acgurl.cucbell.parsing.LibraryOverview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * 超星智慧图书馆门户客户端（https://ilib.cuc.edu.cn，全部公开只读、无需登录）。
 */
class LibraryClient(
    private val client: OkHttpClient,
    private val origin: String = ORIGIN,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** 并发获取实时在馆人数、实时座位占用与馆内平均温度，单项失败互不阻塞。 */
    suspend fun overview(): LibraryOverview = coroutineScope {
        val occupancyDeferred = async {
            runCatching {
                val data = getEngineData(ENGINE_OCCUPANCY, size = 1)
                LibraryNormalizer.parseEngineRatio(data)
            }.onFailure { if (it is CancellationException) throw it }
        }
        val seatsDeferred = async {
            runCatching {
                val data = getEngineData(ENGINE_SEATS, size = 1)
                LibraryNormalizer.parseEngineRatio(data)
            }.onFailure { if (it is CancellationException) throw it }
        }
        val tempDeferred = async {
            runCatching {
                val root = getJson("/app/zcwlw/avg-temperature", expectedCode = 1, label = "馆内温度")
                LibraryNormalizer.parseAvgTemperature(root["data"] as? JsonObject)
            }.onFailure { if (it is CancellationException) throw it }
        }

        val occRes = occupancyDeferred.await()
        val seatRes = seatsDeferred.await()
        val tempRes = tempDeferred.await()

        val occ = occRes.getOrNull()
        val seats = seatRes.getOrNull()
        val temp = tempRes.getOrNull()

        if (occ == null && seats == null && temp == null) {
            val firstErr = occRes.exceptionOrNull() ?: seatRes.exceptionOrNull() ?: tempRes.exceptionOrNull()
            throw (firstErr ?: UpstreamException.UpstreamFailure("无法获取图书馆实时数据"))
        }

        val effectiveOccupancy = occ ?: seats
        val occupancyEstimated = occ == null && seats != null

        LibraryOverview(
            occupancy = effectiveOccupancy,
            seats = seats,
            avgTemperature = temp,
            occupancyEstimatedFromSeats = occupancyEstimated,
        )
    }

    suspend fun news(page: Int = 1, pageSize: Int = 15): LibraryNewsPage {
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 50)
        val path = "/engine2/data/api-v2/0/type/datas?e=$ENGINE_NEWS&t=&ap=$safeSize&sw=&p2=$safeSize&p=$safePage&nv=true&m=0"
        val root = getJson(path, expectedCode = 1, label = "图书馆资讯")
        return LibraryNormalizer.parseNewsPage(root["data"] as? JsonObject, fallbackPage = safePage)
    }

    suspend fun databases(): List<LibraryDatabase> {
        val root = getJson("/db/api/newDbsList?sw=&type=&intranet=false", expectedCode = 1000, label = "图书馆数据库")
        return LibraryNormalizer.parseDatabases(root["data"] as? JsonArray)
    }

    suspend fun databaseDetail(dbId: String): LibraryDatabaseDetail = coroutineScope {
        val cleanId = dbId.trim()
        require(cleanId.isNotEmpty()) { "请提供数据库 ID" }
        val encoded = URLEncoder.encode(cleanId, StandardCharsets.UTF_8.name())

        val detailDeferred = async {
            getJson("/db/api/getDbById?dbid=$encoded", expectedCode = 1000, label = "数据库详情")
        }
        val portalsDeferred = async {
            runCatching {
                getJson("/db/api/getDbpByDbIdAndType?dbid=$encoded&type=0", expectedCode = 1000, label = "数据库入口")
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        }

        val detailRoot = detailDeferred.await()
        val portalsRoot = portalsDeferred.await()
        LibraryNormalizer.parseDatabaseDetail(
            dbId = cleanId,
            dbObj = detailRoot["data"] as? JsonObject,
            portalsArray = portalsRoot?.get("data") as? JsonArray,
        )
    }

    private suspend fun getEngineData(engineId: String, size: Int): JsonObject? {
        val path = "/engine2/data/api-v2/0/type/datas?e=$engineId&t=&ap=$size&sw="
        val root = getJson(path, expectedCode = 1, label = "图书馆实时数据")
        return root["data"] as? JsonObject
    }

    private suspend fun getJson(path: String, expectedCode: Int, label: String): JsonObject {
        val request = Request.Builder()
            .url("$origin$path")
            .get()
            .header("Accept", "application/json, text/plain, */*")
            .header("Referer", "$origin/")
            .build()
        val response = asTransport { UpstreamHttp.execute(client, request) }
        return response.use {
            val text = asTransport { it.body.string() }.trim()
            if (it.code !in 200..299) {
                throw UpstreamException.UpstreamFailure("${label}返回 HTTP ${it.code}")
            }
            if (text.isEmpty() || text.startsWith("<")) {
                throw UpstreamException.UpstreamFailure("${label}返回了无法解析的数据")
            }
            val obj = runCatching { json.parseToJsonElement(text).jsonObject }
                .getOrElse { throw UpstreamException.UpstreamFailure("${label}返回了非 JSON 响应") }
            val code = (obj["code"] as? JsonPrimitive)?.let { p ->
                p.intOrNull ?: p.contentOrNull?.trim()?.toIntOrNull()
            }
            if (code != expectedCode) {
                val msg = (obj["msg"] as? JsonPrimitive)?.contentOrNull?.trim()
                    ?: (obj["message"] as? JsonPrimitive)?.contentOrNull?.trim()
                    ?: "${label}返回错误码 $code"
                throw UpstreamException.UpstreamFailure(msg)
            }
            obj
        }
    }

    companion object {
        const val ORIGIN = "https://ilib.cuc.edu.cn"
        const val ENGINE_OCCUPANCY = "608c2dd9050fe111f00888f10bbd087343c1"
        const val ENGINE_SEATS = "08faf6e515100111f00888f25334f994d77c"
        const val ENGINE_NEWS = "c76e2c123a1a0311ef28b098df0b9aa9dda0"
    }
}
