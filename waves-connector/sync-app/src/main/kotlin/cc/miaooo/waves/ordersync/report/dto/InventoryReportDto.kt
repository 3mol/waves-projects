package cc.miaooo.waves.ordersync.report.dto

import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import java.time.LocalDateTime

data class InventoryReportStateResponse(
    val id: Long?,
    val shopCode: String,
    val platformSku: String,
    val salesPlatform: SalesPlatform,
    val skuCode: String,
    val lastAppliedVersion: Long,
    val lastReportedQty: Int?,
    val lastStatus: InventoryReportStatus,
    val lastExternalRequestId: String?,
    val lastError: String?,
    val lastReportedAt: LocalDateTime?,
    val updatedAt: LocalDateTime?,
    val createdAt: LocalDateTime? = null,
)

data class InventoryReportRecordResponse(
    val id: Long?,
    val reportRequestId: String,
    val shopCode: String,
    val platformSku: String,
    val skuCode: String,
    val salesPlatform: SalesPlatform,
    val sellableQty: Int,
    val reportVersion: Long,
    val forceReport: Boolean,
    val status: InventoryReportStatus,
    val adapterName: String,
    val externalRequestId: String?,
    val responseMessage: String?,
    val createdAt: LocalDateTime?,
)

data class MockPlatformStockResponse(
    val shopCode: String,
    val platformSku: String,
    val skuCode: String,
    val salesPlatform: SalesPlatform,
    val sellableQty: Int,
    val reportVersion: Long,
    val externalRequestId: String,
    val updatedAt: LocalDateTime,
)
