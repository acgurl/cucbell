package com.acgurl.cucbell.parsing

import kotlinx.serialization.Serializable
import kotlin.math.roundToLong

/**
 * 深澜校园网自助平台（inet.cuc.edu.cn）数据模型与 HTML DOM 解析器（对齐引擎 normalize/inet.js）。
 * 零第三方 HTML 解析库依赖。自用场景下学工号/姓名/MAC 直接展示。
 */

@Serializable
data class InetAccount(
    val studentId: String? = null,
    val name: String? = null,
    val status: String? = null,
    val availableTraffic: String? = null,
    val availableTrafficBytes: Long? = null,
    val macAuthEnabled: Boolean? = null,
    val onlineCount: Int? = null,
)

@Serializable
data class InetOnlineDevice(
    val sessionId: String? = null,
    val ip: String? = null,
    val onlineAt: String? = null,
    val usedTraffic: String? = null,
    val usedTrafficBytes: Long? = null,
    val productName: String? = null,
    val mac: String? = null,
    val remark: String? = null,
)

@Serializable
data class InetPackageItem(
    val id: String? = null,
    val name: String? = null,
    val remainingTraffic: String? = null,
    val remainingTrafficBytes: Long? = null,
    val expireAt: String? = null,
    val price: String? = null,
    val priceYuan: Double? = null,
    val totalTraffic: String? = null,
    val totalTrafficBytes: Long? = null,
    val percent: Double? = null,
)

@Serializable
data class InetProduct(
    val id: String? = null,
    val name: String? = null,
    val policy: String? = null,
    val usedTraffic: String? = null,
    val usedTrafficBytes: Long? = null,
    val settlementDate: String? = null,
    val packages: List<InetPackageItem> = emptyList(),
)

@Serializable
data class InetHomeData(
    val account: InetAccount = InetAccount(),
    val onlineDevices: List<InetOnlineDevice> = emptyList(),
    val products: List<InetProduct> = emptyList(),
    val billingExplanation: String? = null,
)

@Serializable
data class InetCenterPackage(
    val name: String? = null,
    val productName: String? = null,
    val purchasedAt: String? = null,
    val remainingTraffic: String? = null,
    val remainingTrafficBytes: Long? = null,
    val expireAt: String? = null,
)

@Serializable
data class InetCenterData(
    val studentId: String? = null,
    val name: String? = null,
    val group: String? = null,
    val email: String? = null,
    val phone: String? = null,
    val accountStatus: String? = null,
    val settlementDate: String? = null,
    val packages: List<InetCenterPackage> = emptyList(),
)

@Serializable
data class InetPackagesSummary(
    val remainingTraffic: String? = null,
    val remainingTrafficBytes: Long? = null,
    val productGroup: String? = null,
    val onlineCount: Int? = null,
    val maxOnline: Int? = null,
    val notice: String? = null,
)

@Serializable
data class InetDetailLogItem(
    val account: String? = null,
    val onlineAt: String? = null,
    val offlineAt: String? = null,
    val mac: String? = null,
    val os: String? = null,
    val ip: String? = null,
    val ipv6: String? = null,
    val productName: String? = null,
    val usedTraffic: String? = null,
    val usedTrafficBytes: Long? = null,
    val duration: String? = null,
)

@Serializable
data class InetDetailLogPage(
    val items: List<InetDetailLogItem> = emptyList(),
    val page: Int = 1,
    val pageSize: Int = 10,
    val total: Int = 0,
    val totalPages: Int = 0,
)

@Serializable
data class InetPayLogItem(
    val id: String? = null,
    val time: String? = null,
    val type: String? = null,
    val amount: String? = null,
    val amountYuan: Double? = null,
    val payMethod: String? = null,
    val status: String? = null,
)

@Serializable
data class InetPayLogPage(
    val items: List<InetPayLogItem> = emptyList(),
    val page: Int = 1,
    val pageSize: Int = 10,
    val total: Int = 0,
    val totalPages: Int = 0,
)

data class InetPagination(
    val page: Int,
    val pageSize: Int,
    val total: Int?,
    val totalPages: Int,
)

/** 无感知认证页绑定的设备（只读展示，不提供锁定/解锁操作）。 */
@Serializable
data class InetMacAuthDevice(
    val name: String? = null,
    val mac: String? = null,
    val addedAt: String? = null,
    val locked: Boolean? = null,
)

@Serializable
data class InetMacAuthData(
    val enabled: Boolean? = null,
    val devices: List<InetMacAuthDevice> = emptyList(),
)

@Serializable
data class InetSuspensionRecord(
    val stoppedAt: String? = null,
    val resumedAt: String? = null,
    val duration: String? = null,
    val status: String? = null,
)

@Serializable
data class InetSuspensionData(
    val status: String? = null,
    val description: String? = null,
    val records: List<InetSuspensionRecord> = emptyList(),
)

@Serializable
data class InetAuthLogItem(
    val time: String? = null,
    val ip: String? = null,
    val mac: String? = null,
    val result: String? = null,
    val reason: String? = null,
)

@Serializable
data class InetAuthLogPage(
    val items: List<InetAuthLogItem> = emptyList(),
    val page: Int = 1,
    val pageSize: Int = 10,
    val total: Int = 0,
    val totalPages: Int = 0,
)

object InetNormalizer {

    private data class TagBlock(
        val html: String,
        val start: Int,
        val end: Int,
    )

    private data class TableCell(
        val tag: String,
        val html: String,
        val text: String,
    )

    private data class TableRow(
        val html: String,
        val attrs: String,
        val className: String,
        val dataKey: String?,
        val cells: List<TableCell>,
    )

    private data class ParsedTable(
        val headers: List<String>,
        val rows: List<TableRow>,
    )

    private val SCRIPT_RE = Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE)
    private val STYLE_RE = Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE)
    private val ANY_TAG_RE = Regex("""<[^>]+>""")
    private val MULTI_WS_RE = Regex("""\s+""")
    private val TRAFFIC_RE = Regex("""^([\d.]+)\s*(TB?|GB?|MB?|KB?|B)\b""", RegexOption.IGNORE_CASE)

    fun cleanText(html: String?): String {
        if (html == null) return ""
        val stripped = html
            .replace(SCRIPT_RE, " ")
            .replace(STYLE_RE, " ")
            .replace(ANY_TAG_RE, " ")
        return decodeHtmlEntities(stripped).replace(MULTI_WS_RE, " ").trim()
    }

    fun textOrNull(value: String?): String? =
        value?.trim()?.takeIf { it.isNotEmpty() }

    fun normalizeOptional(text: String?): String? {
        val value = textOrNull(text) ?: return null
        if (value == "—" || value == "-" || value == "(未设置)" || value == "无") return null
        return value
    }

    fun parseTrafficBytes(text: String?): Long? {
        val value = textOrNull(text) ?: return null
        val match = TRAFFIC_RE.find(value) ?: return null
        val num = match.groupValues[1].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val unit = match.groupValues[2].uppercase().firstOrNull() ?: return null
        val factor = when (unit) {
            'T' -> 1024.0 * 1024 * 1024 * 1024
            'G' -> 1024.0 * 1024 * 1024
            'M' -> 1024.0 * 1024
            'K' -> 1024.0
            'B' -> 1.0
            else -> 1.0
        }
        return (num * factor).roundToLong()
    }

    fun parseAmountYuan(text: String?): Double? {
        val value = textOrNull(text) ?: return null
        if (value == "免费") return 0.0
        val cleaned = value.replace(Regex("""[¥￥元,\s]"""), "")
        return cleaned.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun parseInetHome(html: String): InetHomeData {
        var studentId: String? = null
        var name: String? = null
        var status: String? = null
        var availableTraffic: String? = null
        var availableTrafficBytes: Long? = null
        var macAuthEnabled: Boolean? = null
        var onlineCount: Int? = null

        val userSection = findTagBySelector(html, "div", Regex("""class=["'][^"']*\bquery-user\b""", RegexOption.IGNORE_CASE))
        if (userSection != null) {
            val liRe = Regex("""<li[^>]*class=["'][^"']*list-group-item[^"']*["'][^>]*>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
            val labelRe = Regex("""<label[^>]*>([\s\S]*?)</label>""", RegexOption.IGNORE_CASE)
            for (match in liRe.findAll(userSection.html)) {
                val itemHtml = match.groupValues[1]
                val labelMatch = labelRe.find(itemHtml) ?: continue
                val label = cleanText(labelMatch.groupValues[1]).replace(Regex("""[：:]$"""), "")
                val rawVal = cleanText(itemHtml.substring(labelMatch.range.last + 1))
                when (label) {
                    "学工号" -> studentId = textOrNull(rawVal)
                    "姓名" -> name = textOrNull(rawVal)
                    "账户状态" -> status = textOrNull(rawVal)
                    "总可用流量" -> {
                        availableTraffic = textOrNull(rawVal)
                        availableTrafficBytes = parseTrafficBytes(rawVal)
                    }
                    "无感知认证" -> macAuthEnabled = when (rawVal) {
                        "已开启" -> true
                        "已关闭" -> false
                        else -> null
                    }
                    "在线设备数量" -> onlineCount = rawVal.toIntOrNull()
                }
            }
        }

        val onlineSection = findTagBySelector(html, "div", Regex("""class=["'][^"']*\bquery-online\b""", RegexOption.IGNORE_CASE))
        val onlineTableBlock = if (onlineSection != null) {
            findTagBySelector(onlineSection.html, "table")
        } else {
            findTagBySelector(html, "table", Regex("""class=["'][^"']*\bhome-device-table\b""", RegexOption.IGNORE_CASE))
        }
        val onlineDevices = mutableListOf<InetOnlineDevice>()
        if (onlineTableBlock != null) {
            for (row in extractTable(onlineTableBlock.html).rows) {
                if (row.cells.size < 5) continue
                val usedTraffic = textOrNull(row.cells[2].text)
                onlineDevices.add(
                    InetOnlineDevice(
                        sessionId = row.dataKey,
                        ip = textOrNull(row.cells[0].text),
                        onlineAt = textOrNull(row.cells[1].text),
                        usedTraffic = usedTraffic,
                        usedTrafficBytes = parseTrafficBytes(usedTraffic),
                        productName = textOrNull(row.cells[3].text),
                        mac = textOrNull(row.cells[4].text),
                        remark = row.cells.getOrNull(5)?.let { normalizeOptional(it.text) },
                    ),
                )
            }
        }

        val w5Container = findTagBySelector(html, "div", Regex("""id=["']w5-container["']""", RegexOption.IGNORE_CASE))
            ?: findTagBySelector(html, "div", Regex("""id=["']w5["']""", RegexOption.IGNORE_CASE))
        val products = mutableListOf<InetProduct>()
        if (w5Container != null) {
            val w5Table = findTagBySelector(w5Container.html, "table")
            if (w5Table != null) {
                val parsed = extractTable(w5Table.html)
                for (row in parsed.rows) {
                    if (Regex("""\bkv-expand-detail-row\b""", RegexOption.IGNORE_CASE).containsMatchIn(row.className)) {
                        val lastIndex = products.lastIndex
                        if (lastIndex >= 0) {
                            val subTable = findTagBySelector(row.html, "table")
                            if (subTable != null) {
                                val pkgList = mutableListOf<InetPackageItem>()
                                for (pkgRow in extractTable(subTable.html).rows) {
                                    if (pkgRow.cells.size < 4) continue
                                    val remaining = textOrNull(pkgRow.cells[1].text)
                                    val price = textOrNull(pkgRow.cells[3].text)
                                    val statsText = pkgRow.cells.getOrNull(4)?.text.orEmpty()
                                    val totalMatch = Regex("""总流量[：:]\s*([^\s]+)""").find(statsText)
                                    val pctMatch = Regex("""(\d+(?:\.\d+)?)\s*%""").find(statsText)
                                    val totalTraffic = totalMatch?.groupValues?.get(1)
                                    pkgList.add(
                                        InetPackageItem(
                                            id = pkgRow.dataKey,
                                            name = textOrNull(pkgRow.cells[0].text),
                                            remainingTraffic = remaining,
                                            remainingTrafficBytes = parseTrafficBytes(remaining),
                                            expireAt = normalizeOptional(pkgRow.cells[2].text),
                                            price = price,
                                            priceYuan = parseAmountYuan(price),
                                            totalTraffic = totalTraffic,
                                            totalTrafficBytes = parseTrafficBytes(totalTraffic),
                                            percent = pctMatch?.groupValues?.get(1)?.toDoubleOrNull(),
                                        ),
                                    )
                                }
                                products[lastIndex] = products[lastIndex].copy(
                                    packages = products[lastIndex].packages + pkgList,
                                )
                            }
                        }
                        continue
                    }

                    if (row.cells.size < 5) continue
                    val used = textOrNull(row.cells[3].text)
                    products.add(
                        InetProduct(
                            id = textOrNull(row.cells[0].text),
                            name = textOrNull(row.cells[1].text),
                            policy = textOrNull(row.cells[2].text),
                            usedTraffic = used,
                            usedTrafficBytes = parseTrafficBytes(used),
                            settlementDate = normalizeOptional(row.cells[4].text),
                            packages = emptyList(),
                        ),
                    )
                }
            }
        }

        val billingBlock = findTagBySelector(
            html,
            "div",
            Regex("""class=["'][^"']*\bhome-billing-explanation\b""", RegexOption.IGNORE_CASE),
        )
        val billingExplanation = billingBlock?.let { htmlToPlainText(it.html).takeIf { t -> t.isNotBlank() } }

        return InetHomeData(
            account = InetAccount(
                studentId = studentId,
                name = name,
                status = status,
                availableTraffic = availableTraffic,
                availableTrafficBytes = availableTrafficBytes,
                macAuthEnabled = macAuthEnabled,
                onlineCount = onlineCount,
            ),
            onlineDevices = onlineDevices,
            products = products,
            billingExplanation = billingExplanation,
        )
    }

    fun parseInetCenter(html: String): InetCenterData {
        val detailsBlock = findTagBySelector(
            html,
            "div",
            Regex("""class=["'][^"']*\bcenter-profile-details\b""", RegexOption.IGNORE_CASE),
        )
        var group: String? = null
        var name: String? = null
        var studentId: String? = null

        if (detailsBlock != null) {
            Regex("""<h1[^>]*>([\s\S]*?)</h1>""", RegexOption.IGNORE_CASE).find(detailsBlock.html)?.let {
                name = textOrNull(cleanText(it.groupValues[1]))
            }
            Regex("""<p[^>]*class=["'][^"']*\bcenter-group\b[^"']*["'][^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
                .find(detailsBlock.html)?.let {
                    group = textOrNull(cleanText(it.groupValues[1]))
                }
            Regex("""学工号[：:]\s*([^\s<]+)""").find(cleanText(detailsBlock.html))?.let {
                studentId = textOrNull(it.groupValues[1])
            }
        }

        var email: String? = null
        var phone: String? = null
        val fieldGrid = findTagBySelector(html, "div", Regex("""class=["'][^"']*\bcenter-field-grid\b""", RegexOption.IGNORE_CASE))
        if (fieldGrid != null) {
            val inner = unwrapTag(fieldGrid.html, "div")
            for (card in findAllDirectChildren(inner, "div")) {
                val labelBlock = findTagBySelector(card.html, "div", Regex("""class=["'][^"']*\bcenter-field-label\b""", RegexOption.IGNORE_CASE))
                val valBlock = findTagBySelector(card.html, "div", Regex("""class=["'][^"']*\bcenter-field-value\b""", RegexOption.IGNORE_CASE))
                if (labelBlock == null || valBlock == null) continue
                val label = cleanText(labelBlock.html)
                val value = cleanText(valBlock.html)
                when (label) {
                    "学工号" -> studentId = textOrNull(value)
                    "用户姓名", "姓名" -> name = textOrNull(value)
                    "邮箱" -> email = normalizeOptional(value)
                    "手机号" -> phone = normalizeOptional(value)
                }
            }
        }

        var accountStatus: String? = null
        var settlementDate: String? = null
        val statusGrid = findTagBySelector(html, "div", Regex("""class=["'][^"']*\bcenter-status-grid\b""", RegexOption.IGNORE_CASE))
        if (statusGrid != null) {
            val inner = unwrapTag(statusGrid.html, "div")
            for (item in findAllDirectChildren(inner, "div")) {
                val labelBlock = findTagBySelector(item.html, "div", Regex("""class=["'][^"']*\bcenter-status-label\b""", RegexOption.IGNORE_CASE))
                val valBlock = findTagBySelector(item.html, "div", Regex("""class=["'][^"']*\bcenter-status-value\b""", RegexOption.IGNORE_CASE))
                if (labelBlock == null || valBlock == null) continue
                val label = cleanText(labelBlock.html)
                val value = cleanText(valBlock.html)
                when (label) {
                    "账户状态" -> accountStatus = textOrNull(value)
                    "结算日期" -> settlementDate = normalizeOptional(value)
                }
            }
        }

        val pkgTable = findTagBySelector(html, "table", Regex("""class=["'][^"']*\bcenter-package-table\b""", RegexOption.IGNORE_CASE))
        val packages = mutableListOf<InetCenterPackage>()
        if (pkgTable != null) {
            for (row in extractTable(pkgTable.html).rows) {
                if (row.cells.size < 5) continue
                val remaining = textOrNull(row.cells[3].text)
                packages.add(
                    InetCenterPackage(
                        name = textOrNull(row.cells[0].text),
                        productName = textOrNull(row.cells[1].text),
                        purchasedAt = normalizeOptional(row.cells[2].text),
                        remainingTraffic = remaining,
                        remainingTrafficBytes = parseTrafficBytes(remaining),
                        expireAt = normalizeOptional(row.cells[4].text),
                    ),
                )
            }
        }

        return InetCenterData(
            studentId = studentId,
            name = name,
            group = group,
            email = email,
            phone = phone,
            accountStatus = accountStatus,
            settlementDate = settlementDate,
            packages = packages,
        )
    }

    fun parseInetPackages(html: String): InetPackagesSummary {
        val card = findTagBySelector(html, "div", Regex("""class=["'][^"']*\bcurrent-package-card\b""", RegexOption.IGNORE_CASE))
        var remainingTraffic: String? = null
        var productGroup: String? = null
        var onlineCount: Int? = null
        var maxOnline: Int? = null

        if (card != null) {
            val titleBlock = findTagBySelector(card.html, "div", Regex("""class=["'][^"']*\bpkg-title\b""", RegexOption.IGNORE_CASE))
            if (titleBlock != null) {
                val titleText = cleanText(titleBlock.html).replace(Regex("""^当前剩余流量[：:]\s*"""), "")
                remainingTraffic = textOrNull(titleText)
            }
            val descBlock = findTagBySelector(card.html, "div", Regex("""class=["'][^"']*\bpkg-desc\b""", RegexOption.IGNORE_CASE))
            if (descBlock != null) {
                productGroup = textOrNull(cleanText(descBlock.html))
            }
            Regex("""id=["']package-online-count["'][^>]*>([\s\S]*?)</span>""", RegexOption.IGNORE_CASE)
                .find(card.html)?.let { onlineCount = cleanText(it.groupValues[1]).toIntOrNull() }
            Regex("""id=["']package-max-online["'][^>]*>([\s\S]*?)</span>""", RegexOption.IGNORE_CASE)
                .find(card.html)?.let { maxOnline = cleanText(it.groupValues[1]).toIntOrNull() }
        }

        val notice = Regex("""id=["']package-connection-notice["'][^>]*>([\s\S]*?)</span>""", RegexOption.IGNORE_CASE)
            .find(html)?.let { textOrNull(cleanText(it.groupValues[1])) }

        return InetPackagesSummary(
            remainingTraffic = remainingTraffic,
            remainingTrafficBytes = parseTrafficBytes(remainingTraffic),
            productGroup = productGroup,
            onlineCount = onlineCount,
            maxOnline = maxOnline,
            notice = notice,
        )
    }

    fun parseInetDetailLog(
        html: String,
        requestedPage: Int? = null,
        requestedSize: Int? = null,
    ): InetDetailLogPage {
        val tableBlock = findTagBySelector(html, "table", Regex("""class=["'][^"']*\brecords-table\b""", RegexOption.IGNORE_CASE))
        val items = mutableListOf<InetDetailLogItem>()
        if (tableBlock != null) {
            for (row in extractTable(tableBlock.html).rows) {
                if (row.cells.size < 10) continue
                val usedTraffic = textOrNull(row.cells[8].text)
                val ipv6Raw = textOrNull(row.cells[6].text)
                items.add(
                    InetDetailLogItem(
                        account = textOrNull(row.cells[0].text),
                        onlineAt = textOrNull(row.cells[1].text),
                        offlineAt = normalizeOptional(row.cells[2].text),
                        mac = textOrNull(row.cells[3].text),
                        os = normalizeOptional(row.cells[4].text),
                        ip = normalizeOptional(row.cells[5].text),
                        ipv6 = if (ipv6Raw == "::") null else normalizeOptional(ipv6Raw),
                        productName = textOrNull(row.cells[7].text),
                        usedTraffic = usedTraffic,
                        usedTrafficBytes = parseTrafficBytes(usedTraffic),
                        duration = normalizeOptional(row.cells[9].text),
                    ),
                )
            }
        }
        val pageInfo = parsePagination(html, requestedPage, requestedSize)
        return InetDetailLogPage(
            items = items,
            page = pageInfo.page,
            pageSize = pageInfo.pageSize,
            total = pageInfo.total ?: items.size,
            totalPages = pageInfo.totalPages,
        )
    }

    fun parseInetPayLog(
        html: String,
        requestedPage: Int? = null,
        requestedSize: Int? = null,
    ): InetPayLogPage {
        val tableBlock = findTagBySelector(html, "table", Regex("""class=["'][^"']*\brecords-table\b""", RegexOption.IGNORE_CASE))
        val items = mutableListOf<InetPayLogItem>()
        if (tableBlock != null) {
            for (row in extractTable(tableBlock.html).rows) {
                if (row.cells.size < 5) continue
                val amount = textOrNull(row.cells[2].text)
                items.add(
                    InetPayLogItem(
                        id = row.dataKey,
                        time = textOrNull(row.cells[0].text),
                        type = textOrNull(row.cells[1].text),
                        amount = amount,
                        amountYuan = parseAmountYuan(amount),
                        payMethod = textOrNull(row.cells[3].text),
                        status = textOrNull(row.cells[4].text),
                    ),
                )
            }
        }
        val pageInfo = parsePagination(html, requestedPage, requestedSize)
        return InetPayLogPage(
            items = items,
            page = pageInfo.page,
            pageSize = pageInfo.pageSize,
            total = pageInfo.total ?: items.size,
            totalPages = pageInfo.totalPages,
        )
    }

    fun parseInetMacAuth(html: String): InetMacAuthData {
        var enabled: Boolean? = null
        val switchMatch = Regex("""<a\b([^>]*\bauth-switch\b[^>]*)>""", RegexOption.IGNORE_CASE).find(html)
        if (switchMatch != null) {
            when (attrValue(switchMatch.groupValues[1], "aria-checked")?.trim()?.lowercase()) {
                "true" -> enabled = true
                "false" -> enabled = false
            }
        }

        val tableBlock = findTagBySelector(html, "table", Regex("""class=["'][^"']*\bauth-device-table\b""", RegexOption.IGNORE_CASE))
        val devices = mutableListOf<InetMacAuthDevice>()
        if (tableBlock != null) {
            for (row in extractTable(tableBlock.html).rows) {
                if (row.cells.size < 3) continue
                val opsHtml = row.cells.getOrNull(3)?.html.orEmpty()
                val locked = when {
                    Regex("""unlock-mac""", RegexOption.IGNORE_CASE).containsMatchIn(opsHtml) -> true
                    Regex("""lock-mac""", RegexOption.IGNORE_CASE).containsMatchIn(opsHtml) -> false
                    else -> null
                }
                devices.add(
                    InetMacAuthDevice(
                        name = normalizeOptional(row.cells[0].text),
                        mac = textOrNull(row.cells[1].text),
                        addedAt = normalizeOptional(row.cells[2].text),
                        locked = locked,
                    ),
                )
            }
        }

        return InetMacAuthData(enabled = enabled, devices = devices)
    }

    fun parseInetSuspension(html: String): InetSuspensionData {
        val titleBlock = findTagBySelector(html, "div", Regex("""class=["'][^"']*\bsuspension-status-title\b""", RegexOption.IGNORE_CASE))
        val descBlock = findTagBySelector(html, "div", Regex("""class=["'][^"']*\bsuspension-status-desc\b""", RegexOption.IGNORE_CASE))
        val tableBlock = findTagBySelector(html, "table", Regex("""class=["'][^"']*\bsuspension-table\b""", RegexOption.IGNORE_CASE))

        val records = mutableListOf<InetSuspensionRecord>()
        if (tableBlock != null) {
            for (row in extractTable(tableBlock.html).rows) {
                if (row.cells.size < 4) continue
                records.add(
                    InetSuspensionRecord(
                        stoppedAt = normalizeOptional(row.cells[0].text),
                        resumedAt = normalizeOptional(row.cells[1].text),
                        duration = normalizeOptional(row.cells[2].text),
                        status = textOrNull(row.cells[3].text),
                    ),
                )
            }
        }

        return InetSuspensionData(
            status = titleBlock?.let { textOrNull(cleanText(it.html)) },
            description = descBlock?.let { textOrNull(cleanText(it.html)) },
            records = records,
        )
    }

    fun parseInetAuthLog(
        html: String,
        requestedPage: Int? = null,
        requestedSize: Int? = null,
    ): InetAuthLogPage {
        val tableBlock = findTagBySelector(html, "table", Regex("""class=["'][^"']*\brecords-table\b""", RegexOption.IGNORE_CASE))
        val items = mutableListOf<InetAuthLogItem>()
        if (tableBlock != null) {
            for (row in extractTable(tableBlock.html).rows) {
                if (row.cells.size < 5) continue
                items.add(
                    InetAuthLogItem(
                        time = textOrNull(row.cells[0].text),
                        ip = textOrNull(row.cells[1].text),
                        mac = textOrNull(row.cells[2].text),
                        result = textOrNull(row.cells[3].text),
                        reason = normalizeOptional(row.cells[4].text),
                    ),
                )
            }
        }
        val pageInfo = parsePagination(html, requestedPage, requestedSize)
        return InetAuthLogPage(
            items = items,
            page = pageInfo.page,
            pageSize = pageInfo.pageSize,
            total = pageInfo.total ?: items.size,
            totalPages = pageInfo.totalPages,
        )
    }

    fun parsePagination(
        html: String,
        requestedPage: Int? = null,
        requestedSize: Int? = null,
    ): InetPagination {
        val summaryBlock = findTagBySelector(html, "div", Regex("""class=["'][^"']*\bsummary\b""", RegexOption.IGNORE_CASE))
        val summaryText = summaryBlock?.let { cleanText(it.html) }.orEmpty()
        val total = Regex("""共\s*(\d+)\s*条""").find(summaryText)?.groupValues?.get(1)?.toIntOrNull()

        val ulBlock = findTagBySelector(html, "ul", Regex("""class=["'][^"']*\bpagination\b""", RegexOption.IGNORE_CASE))
        var activePage: Int? = null
        var maxPage = 0
        var perPage: Int? = null

        if (ulBlock != null) {
            Regex("""<li[^>]*class=["'][^"']*\bactive\b[^"']*["'][^>]*>[\s\S]*?<a[^>]*>(\d+)</a>""", RegexOption.IGNORE_CASE)
                .find(ulBlock.html)?.let { activePage = it.groupValues[1].toIntOrNull() }

            val linkRe = Regex("""<a\b([^>]*)>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
            for (m in linkRe.findAll(ulBlock.html)) {
                val attrs = m.groupValues[1]
                val href = attrValue(attrs, "href").orEmpty()
                val dataPage = attrValue(attrs, "data-page")
                val labelNum = cleanText(m.groupValues[2]).toIntOrNull()
                if (labelNum != null && labelNum > maxPage) maxPage = labelNum
                if (dataPage != null && Regex("""^\d+$""").matches(dataPage)) {
                    val p = dataPage.toInt() + 1
                    if (p > maxPage) maxPage = p
                }
                Regex("""[?&]page=(\d+)""").find(href)?.groupValues?.get(1)?.toIntOrNull()?.let { p ->
                    if (p > maxPage) maxPage = p
                }
                if (perPage == null) {
                    perPage = Regex("""[?&]per-page=(\d+)""").find(href)?.groupValues?.get(1)?.toIntOrNull()
                }
            }
        }

        val page = activePage ?: requestedPage ?: 1
        val pageSize = (requestedSize ?: perPage ?: 10).coerceAtLeast(1)
        var totalPages = maxPage
        if (total == 0) {
            totalPages = 0
        } else if (total != null) {
            val computed = (total + pageSize - 1) / pageSize
            if (computed > totalPages) totalPages = computed
        }
        return InetPagination(
            page = page,
            pageSize = pageSize,
            total = total,
            totalPages = totalPages,
        )
    }

    private fun extractBalancedTag(html: String, startIndex: Int, tagName: String): TagBlock? {
        if (startIndex < 0 || html.isEmpty()) return null
        val tagRe = Regex("""<(/?)$tagName(?=[\s>/])[^>]*>""", RegexOption.IGNORE_CASE)
        var depth = 0
        var cursor = startIndex
        while (cursor < html.length) {
            val match = tagRe.find(html, cursor) ?: break
            if (match.groupValues[1].isNotEmpty()) {
                depth--
                if (depth == 0) {
                    return TagBlock(
                        html = html.substring(startIndex, match.range.last + 1),
                        start = startIndex,
                        end = match.range.last + 1,
                    )
                }
            } else {
                depth++
            }
            cursor = match.range.last + 1
        }
        return null
    }

    private fun findTagBySelector(
        html: String,
        tagName: String,
        attrPattern: Regex? = null,
    ): TagBlock? {
        val openRe = Regex("""<$tagName\b([^>]*)>""", RegexOption.IGNORE_CASE)
        for (match in openRe.findAll(html)) {
            if (attrPattern == null || attrPattern.containsMatchIn(match.groupValues[1])) {
                return extractBalancedTag(html, match.range.first, tagName)
            }
        }
        return null
    }

    private fun findAllDirectChildren(innerHtml: String, tagName: String): List<TagBlock> {
        val results = mutableListOf<TagBlock>()
        val tagRe = Regex("""<$tagName(?=[\s>/])""", RegexOption.IGNORE_CASE)
        var cursor = 0
        while (cursor < innerHtml.length) {
            val match = tagRe.find(innerHtml, cursor) ?: break
            val block = extractBalancedTag(innerHtml, match.range.first, tagName) ?: break
            results.add(block)
            cursor = block.end
        }
        return results
    }

    private fun unwrapTag(tagHtml: String, tagName: String): String =
        tagHtml
            .replace(Regex("""^<$tagName\b[^>]*>""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""</$tagName>\s*$""", RegexOption.IGNORE_CASE), "")

    private fun attrValue(attrs: String, name: String): String? {
        val re = Regex("""(?:^|\s)$name\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
        val match = re.find(attrs) ?: return null
        val raw = match.groups[1]?.value ?: match.groups[2]?.value ?: match.groups[3]?.value ?: return null
        return decodeHtmlEntities(raw)
    }

    private fun extractCells(trHtml: String): List<TableCell> {
        val inner = unwrapTag(trHtml, "tr")
        val cellRe = Regex("""<(t[dh])(?=[\s>/])""", RegexOption.IGNORE_CASE)
        val cells = mutableListOf<TableCell>()
        var cursor = 0
        while (cursor < inner.length) {
            val match = cellRe.find(inner, cursor) ?: break
            val tag = match.groupValues[1].lowercase()
            val block = extractBalancedTag(inner, match.range.first, tag) ?: break
            val content = block.html
                .replace(Regex("""^<t[dh]\b[^>]*>""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""</t[dh]>\s*$""", RegexOption.IGNORE_CASE), "")
            cells.add(
                TableCell(
                    tag = tag,
                    html = content,
                    text = cleanText(content),
                ),
            )
            cursor = block.end
        }
        return cells
    }

    private fun extractTable(tableHtml: String): ParsedTable {
        val thead = findTagBySelector(tableHtml, "thead")
        val tbody = findTagBySelector(tableHtml, "tbody")
        val headers = mutableListOf<String>()
        if (thead != null) {
            val trs = findAllDirectChildren(unwrapTag(thead.html, "thead"), "tr")
            if (trs.isNotEmpty()) {
                extractCells(trs.first().html).forEach { headers.add(it.text) }
            }
        }
        val rows = mutableListOf<TableRow>()
        if (tbody != null) {
            val bodyInner = unwrapTag(tbody.html, "tbody")
            val emptyClassRe = Regex("""class=["'][^"']*(?:empty|suspension-empty)""", RegexOption.IGNORE_CASE)
            for (tr in findAllDirectChildren(bodyInner, "tr")) {
                val attrs = Regex("""^<tr\b([^>]*)>""", RegexOption.IGNORE_CASE)
                    .find(tr.html)?.groupValues?.get(1).orEmpty()
                val cls = attrValue(attrs, "class").orEmpty()
                val cells = extractCells(tr.html)
                if (cells.size == 1 && emptyClassRe.containsMatchIn(tr.html)) continue
                rows.add(
                    TableRow(
                        html = tr.html,
                        attrs = attrs,
                        className = cls,
                        dataKey = attrValue(attrs, "data-key"),
                        cells = cells,
                    ),
                )
            }
        }
        return ParsedTable(headers = headers, rows = rows)
    }
}
