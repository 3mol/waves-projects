package cc.miaooo.waves.ordersync.writeback.dto

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.writeback.WritebackStatus
import java.time.LocalDateTime

data class FulfillmentWritebackResponse(
    val id: Long?,
    val packageCode: String,
    val salesOrderCode: String,
    val platformOrderNo: String,
    val fulfillmentOrderCode: String,
    val shipmentCode: String,
    val channelCode: String,
    val trackingNo: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val status: WritebackStatus,
    val adapterName: String,
    val externalFulfillmentId: String?,
    val externalShipmentId: String?,
    val retryCount: Int,
    val lastError: String?,
    val lastAttemptedAt: LocalDateTime?,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)

data class OrderCancelWritebackResponse(
    val id: Long?,
    val salesOrderCode: String,
    val platformOrderNo: String,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val reason: String?,
    val status: WritebackStatus,
    val adapterName: String,
    val retryCount: Int,
    val lastError: String?,
    val lastAttemptedAt: LocalDateTime?,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime,
)
