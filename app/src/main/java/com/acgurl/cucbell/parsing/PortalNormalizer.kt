package com.acgurl.cucbell.parsing

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * i.cuc.edu.cn 校园通知公告（/qljggfw/sys/lwPsTzggApp）模型与归一化（对齐引擎 normalize/portal.js）。
 */

@Serializable
data class NoticeColumn(
    val id: String? = null,
    val name: String? = null,
    val nameEn: String? = null,
    val description: String? = null,
    val audience: String? = null,
    val order: Int? = null,
)

@Serializable
data class NoticeAttachment(
    val id: String? = null,
    val name: String? = null,
    val url: String? = null,
)

@Serializable
data class NoticeItem(
    val id: String? = null,
    val title: String? = null,
    val summary: String? = null,
    val columnId: String? = null,
    val columnName: String? = null,
    val department: String? = null,
    val publisherId: String? = null,
    val publisher: String? = null,
    val publishTime: String? = null,
    val expireTime: String? = null,
    val read: Boolean = false,
    val pinned: Boolean = false,
    val pcUrl: String? = null,
    val mobileUrl: String? = null,
    val attachments: List<NoticeAttachment> = emptyList(),
)

@Serializable
data class NoticePage(
    val columnId: String? = null,
    val page: Int = 1,
    val pageSize: Int = 20,
    val total: Int = 0,
    val totalPages: Int = 0,
    val items: List<NoticeItem> = emptyList(),
)

@Serializable
data class NoticeDetail(
    val id: String? = null,
    val title: String? = null,
    val columnId: String? = null,
    val department: String? = null,
    val publisherId: String? = null,
    val publisher: String? = null,
    val publishTime: String? = null,
    val channels: List<String> = emptyList(),
    val readCount: Int? = null,
    val content: String? = null,
    val attachments: List<NoticeAttachment> = emptyList(),
)

object PortalNormalizer {

    private val LIST_SEP_RE = Regex("""[,，、]""")

    fun normalizeNoticeColumn(row: JsonObject?): NoticeColumn {
        val r = row ?: JsonObject(emptyMap())
        return NoticeColumn(
            id = r["LMDM"].stringOrNull(),
            name = r["LMMC"].textOrNull(),
            nameEn = r["LMMC_YW"].textOrNull(),
            description = r["ZTMS"].textOrNull(),
            audience = r["LLQX"].textOrNull(),
            order = r["PX"].intOrNullSafe(),
        )
    }

    fun normalizeNoticeItem(row: JsonObject?): NoticeItem {
        val r = row ?: JsonObject(emptyMap())
        return NoticeItem(
            id = r["GGDM"].stringOrNull(),
            title = r["GGBT"].textOrNull(),
            summary = r["GGZY"].textOrNull(),
            columnId = r["LMDM"].stringOrNull(),
            columnName = r["LMDM_DISPLAY"].textOrNull(),
            department = r["FBBM"].textOrNull(),
            publisherId = r["FBR"].stringOrNull(),
            publisher = r["FBRXM"].textOrNull(),
            publishTime = r["FBSJ"].textOrNull(),
            expireTime = r["YXSJ"].textOrNull(),
            read = r["SFYD"].stringOrNull() == "1",
            pinned = r["SFZD"].stringOrNull() == "1",
            pcUrl = r["PCURL"].textOrNull(),
            mobileUrl = r["YDURL"].textOrNull(),
            attachments = parseNoticeAttachments(
                fj = r["FJ"].textOrNull(),
                fileName = r["FILE_NAME"].textOrNull(),
                fjList = null,
            ),
        )
    }

    fun normalizeNoticeDetail(data: JsonObject?): NoticeDetail {
        val payload = data ?: JsonObject(emptyMap())
        val g = payload["GG_DATA"] as? JsonObject ?: payload
        val channels = splitList(g["TXFS_DISPLAY"].textOrNull())
        val fjList = payload["FJ_LIST"] as? JsonArray
        val contentText = htmlToPlainText(g["GGNR"].stringOrNull()).takeIf { it.isNotBlank() }

        return NoticeDetail(
            id = g["GGDM"].stringOrNull(),
            title = g["GGBT"].textOrNull(),
            columnId = g["LMDM"].stringOrNull(),
            department = g["FBBM_DISPLAY"].textOrNull() ?: g["FBBM"].textOrNull(),
            publisherId = g["FBR"].stringOrNull(),
            publisher = g["FBRXM"].textOrNull(),
            publishTime = g["FBSJ"].textOrNull(),
            channels = channels,
            readCount = g["YDS"].intOrNullSafe(),
            content = contentText,
            attachments = parseNoticeAttachments(
                fj = g["FJ"].textOrNull(),
                fileName = g["FILE_NAME"].textOrNull(),
                fjList = fjList,
            ),
        )
    }

    fun parseNoticeAttachments(
        fj: String?,
        fileName: String?,
        fjList: JsonArray?,
    ): List<NoticeAttachment> {
        if (fjList != null && fjList.isNotEmpty()) {
            return fjList.mapNotNull { elem ->
                val f = elem as? JsonObject ?: return@mapNotNull null
                val id = f["FJ"].stringOrNull()
                    ?: f["WID"].stringOrNull()
                    ?: f["id"].stringOrNull()
                    ?: f["fileId"].stringOrNull()
                val name = f["FILE_NAME"].textOrNull()
                    ?: f["fileName"].textOrNull()
                    ?: f["name"].textOrNull()
                    ?: f["MC"].textOrNull()
                val url = f["URL"].textOrNull()
                    ?: f["url"].textOrNull()
                    ?: f["downloadUrl"].textOrNull()
                if (id == null && name == null && url == null) {
                    null
                } else {
                    NoticeAttachment(id = id, name = name, url = url)
                }
            }
        }
        val ids = splitList(fj)
        val names = splitList(fileName)
        val count = maxOf(ids.size, names.size)
        if (count == 0) return emptyList()
        val items = mutableListOf<NoticeAttachment>()
        for (i in 0 until count) {
            val id = ids.getOrNull(i)
            val name = names.getOrNull(i)
            if (id != null || name != null) {
                items.add(NoticeAttachment(id = id, name = name))
            }
        }
        return items
    }

    private fun splitList(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        return value.split(LIST_SEP_RE).map { it.trim() }.filter { it.isNotEmpty() }
    }
}

private fun JsonElement?.stringOrNull(): String? {
    if (this == null || this is JsonNull) return null
    val prim = this as? JsonPrimitive ?: return null
    val content = prim.contentOrNull ?: return null
    return content.takeIf { it.isNotEmpty() }
}

private fun JsonElement?.textOrNull(): String? =
    stringOrNull()?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonElement?.intOrNullSafe(): Int? {
    if (this == null || this is JsonNull) return null
    val prim = this as? JsonPrimitive ?: return null
    return prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull()
}
