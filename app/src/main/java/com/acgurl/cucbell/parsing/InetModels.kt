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

