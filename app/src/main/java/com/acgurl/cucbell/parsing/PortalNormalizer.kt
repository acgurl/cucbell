package com.acgurl.cucbell.parsing

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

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

@Serializable
data class PortalAdminTodo(
    val id: String? = null,
    val title: String? = null,
    val source: String? = null,
    val time: String? = null,
    val status: String? = null,
    val url: String? = null,
)

@Serializable
data class MessageApp(
    val appId: String? = null,
    val name: String? = null,
    val total: Int? = null,
    val unread: Int? = null,
    val unexpiredUnread: Int? = null,
    val latestTime: String? = null,
    val latestContent: String? = null,
)

@Serializable
data class MessageItem(
    val id: String? = null,
    val msgId: String? = null,
    val appId: String? = null,
    val appName: String? = null,
    val title: String? = null,
    val content: String? = null,
    val sendTime: String? = null,
    val read: Boolean = false,
    val collected: Boolean = false,
    val pcUrl: String? = null,
    val mobileUrl: String? = null,
    val inboxUrl: String? = null,
)

@Serializable
data class MessagePage(
    val appId: String? = null,
    val page: Int = 1,
    val pageSize: Int = 20,
    val total: Int = 0,
    val totalPages: Int = 0,
    val unreadCount: Int = 0,
    val items: List<MessageItem> = emptyList(),
)

@Serializable
data class MessageAttachment(
    val id: String? = null,
    val name: String? = null,
    val size: Long? = null,
    val type: String? = null,
)

@Serializable
data class MessageDetail(
    val msgId: String? = null,
    val appName: String? = null,
    val title: String? = null,
    val content: String? = null,
    val sendTime: String? = null,
    val channels: List<String> = emptyList(),
    val pcUrl: String? = null,
    val mobileUrl: String? = null,
    val urlDesc: String? = null,
    val attachments: List<MessageAttachment> = emptyList(),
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

    /* ───────────── 消息中心（/message_pocket_web） ───────────── */

    private val MESSAGE_SEND_TYPE_LABELS = mapOf(
        "2" to "中传APP",
        "3" to "邮箱",
        "4" to "短信",
        "5" to "企业微信",
        "7" to "微信服务号",
    )

    private val TAG_STRIP_RE = Regex("""<[^>]+>""")
    private val WS_COLLAPSE_RE = Regex("""\s+""")

    fun messageSendTypeLabel(code: String?): String? {
        val key = code?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return MESSAGE_SEND_TYPE_LABELS[key] ?: key
    }

    /** 消息标题：上游可能带 HTML 标签与实体，剥离后压缩空白。 */
    fun messageTitle(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val stripped = TAG_STRIP_RE.replace(value, "")
        val decoded = decodeHtmlEntities(stripped).replace(WS_COLLAPSE_RE, " ").trim()
        return decoded.takeIf { it.isNotEmpty() }
    }

    /** 消息正文：HTML 转纯文本后压缩为单行，便于列表摘要展示。 */
    fun messageSummary(value: String?): String? {
        if (value.isNullOrBlank()) return null
        val text = htmlToPlainText(value).replace(WS_COLLAPSE_RE, " ").trim()
        return text.takeIf { it.isNotEmpty() }
    }

    private fun messageAppId(row: JsonObject): String? {
        row["appId"].stringOrNull()?.let { return it }
        val source = row["inboxUrl"].textOrNull() ?: row["urlDesc"].textOrNull() ?: return null
        val match = APP_ID_IN_URL_RE.find(source) ?: return null
        return match.groupValues[1].takeIf { it.isNotEmpty() }
    }

    fun normalizeMessageApp(row: JsonObject?): MessageApp? {
        val r = row ?: return null
        val appId = r["appId"].stringOrNull()
        val name = r["appName"].textOrNull()
        if (appId == null && name == null) return null
        return MessageApp(
            appId = appId,
            name = name,
            total = r["total"].intOrNullSafe(),
            unread = r["unReadMsgCount"].intOrNullSafe(),
            unexpiredUnread = r["unexpiredUnreadNum"].intOrNullSafe(),
            latestTime = r["latestMsgSendDate"].textOrNull(),
            latestContent = messageSummary(r["latestMsgContent"].stringOrNull()),
        )
    }

    fun normalizeMessageItem(row: JsonObject?): MessageItem? {
        val r = row ?: return null
        val id = r["id"].stringOrNull()
        val msgId = r["msgId"].stringOrNull()
        val title = messageTitle(r["msgTitle"].stringOrNull())
        if (id == null && msgId == null && title == null) return null
        return MessageItem(
            id = id,
            msgId = msgId,
            appId = messageAppId(r),
            appName = r["appName"].textOrNull(),
            title = title,
            content = messageSummary(r["msgContent"].stringOrNull()),
            sendTime = r["msgSendDate"].textOrNull(),
            read = r["isReaded"].intOrNullSafe() == 1,
            collected = r["collected"].intOrNullSafe() == 1,
            pcUrl = r["pcUrl"].textOrNull(),
            mobileUrl = r["mobileUrl"].textOrNull(),
            inboxUrl = r["inboxUrl"].textOrNull(),
        )
    }

    fun normalizeMessageAttachment(row: JsonObject?): MessageAttachment? {
        val r = row ?: return null
        val id = r["id"].stringOrNull()
        val name = r["originalFileName"].textOrNull() ?: r["fileName"].textOrNull()
        if (id == null && name == null) return null
        return MessageAttachment(
            id = id,
            name = name,
            size = r["fileSize"].longOrNullSafe(),
            type = r["fileType"].textOrNull(),
        )
    }

    /* ───────────── 融合门户行政待办（/execCardMethod，CUS_CARD_CUC_TODOTASK） ───────────── */

    /**
     * 行政待办卡片单条归一化（对齐引擎 `normalizePortalAdminTodo`）。
     * 上游字段可能按 taskName/systemName/createTime/pcUrl 或 title/source/time/url 两套命名返回，
     * 也可能用 `wid` / `taskId` 代替 `id`，因此全部做容错取值。
     */
    fun normalizeAdminTodo(row: JsonObject?): PortalAdminTodo? {
        val r = row ?: return null
        val id = r["id"].stringOrNull() ?: r["wid"].stringOrNull() ?: r["taskId"].stringOrNull()
        val title = r["title"].textOrNull()
            ?: r["taskName"].textOrNull()
            ?: r["subject"].textOrNull()
            ?: r["name"].textOrNull()
        if (id == null && title == null) return null
        return PortalAdminTodo(
            id = id,
            title = title,
            source = r["appName"].textOrNull()
                ?: r["systemName"].textOrNull()
                ?: r["source"].textOrNull(),
            time = r["createTime"].textOrNull()
                ?: r["startTime"].textOrNull()
                ?: r["time"].textOrNull(),
            status = r["status"].textOrNull() ?: r["state"].textOrNull(),
            url = r["url"].textOrNull()
                ?: r["pcUrl"].textOrNull()
                ?: r["taskUrl"].textOrNull(),
        )
    }

    /**
     * 从卡片 `data` 提取行政待办数组：兼容数组、`{ list/rows/records/todos/tasks/data }` 容器，
     * 以及 `data` 本身为二次 JSON 字符串或单条对象的结构（设计 §10 可空解析、单条跳过）。
     */
    fun extractAdminTodos(data: JsonElement?): List<PortalAdminTodo> {
        val decoded = decodeJsonElement(data) ?: return emptyList()
        val rows = when (decoded) {
            is JsonArray -> decoded
            is JsonObject -> {
                val container = decoded["list"]
                    ?: decoded["rows"]
                    ?: decoded["records"]
                    ?: decoded["todos"]
                    ?: decoded["tasks"]
                    ?: decoded["data"]
                when (val inner = decodeJsonElement(container)) {
                    is JsonArray -> inner
                    is JsonObject -> listOf(inner)
                    else -> if (decoded["title"] != null || decoded["taskName"] != null) {
                        listOf(decoded)
                    } else {
                        JsonArray(emptyList())
                    }
                }
            }
            else -> return emptyList()
        }
        return rows.mapNotNull { it as? JsonObject }.mapNotNull { normalizeAdminTodo(it) }
    }

    /**
     * 合并两张行政待办卡片（主卡 + 列表卡）并按 `id`（缺省时 `title|time`）去重。
     * 与引擎一致：主卡优先，重复项保留先到者。
     */
    fun mergeAdminTodos(
        primary: List<PortalAdminTodo>,
        secondary: List<PortalAdminTodo>,
    ): List<PortalAdminTodo> {
        val merged = LinkedHashMap<String, PortalAdminTodo>()
        for (item in primary + secondary) {
            val key = item.id ?: listOfNotNull(item.title, item.time).joinToString("|")
            if (key.isEmpty()) continue
            if (!merged.containsKey(key)) merged[key] = item
        }
        return merged.values.toList()
    }

    /** 兼容上游偶尔把 `data` 再套一层 JSON 字符串的返回。 */
    private fun decodeJsonElement(element: JsonElement?): JsonElement? {
        if (element == null || element is JsonNull) return null
        val prim = element as? JsonPrimitive ?: return element
        if (!prim.isString) return element
        val content = prim.contentOrNull?.trim().takeIf { !it.isNullOrEmpty() } ?: return null
        return runCatching { Json.parseToJsonElement(content) }.getOrNull()
    }

    fun normalizeMessageDetail(row: JsonObject?): MessageDetail? {
        val r = row ?: return null
        val msgId = r["msgId"].stringOrNull()
        val title = messageTitle(r["msgTitle"].stringOrNull())
        val content = htmlToPlainText(r["msgContent"].stringOrNull()).takeIf { it.isNotBlank() }
        if (msgId == null && title == null && content == null) return null
        val sendTypes = (r["sendType"] as? JsonArray).orEmpty()
            .mapNotNull { it.stringOrNull() }
            .mapNotNull { messageSendTypeLabel(it) }
        return MessageDetail(
            msgId = msgId,
            appName = r["appName"].textOrNull(),
            title = title,
            content = content,
            sendTime = r["msgSendDate"].textOrNull(),
            channels = sendTypes.distinct(),
            pcUrl = r["pcRedirectUrl"].textOrNull(),
            mobileUrl = r["mobileRedirectUrl"].textOrNull(),
            urlDesc = r["urlDesc"].textOrNull(),
            attachments = (r["attachments"] as? JsonArray).orEmpty()
                .mapNotNull { normalizeMessageAttachment(it as? JsonObject) },
        )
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

private fun JsonElement?.longOrNullSafe(): Long? {
    if (this == null || this is JsonNull) return null
    val prim = this as? JsonPrimitive ?: return null
    return prim.longOrNull ?: prim.contentOrNull?.trim()?.toLongOrNull()
}

private val APP_ID_IN_URL_RE = Regex("""[?&#]appId=([^&#]+)""")

private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())
