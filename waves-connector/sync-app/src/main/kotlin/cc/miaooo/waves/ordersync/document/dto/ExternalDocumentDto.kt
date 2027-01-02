package cc.miaooo.waves.ordersync.document.dto

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.document.DocumentProjectionStatus
import java.time.LocalDateTime

data class ExternalOrderDocumentResponse(
    val id: Long?,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val adapterName: String,
    val externalOrderId: String,
    val statusHint: String?,
    val paymentStatusHint: String?,
    val rawPayload: String,
    val payloadHash: String,
    val projectionStatus: DocumentProjectionStatus,
    val mapperVersion: Int,
    val mappedOrderCode: String?,
    val targetEventId: String?,
    val replayCount: Int,
    val lastReplayedAt: LocalDateTime?,
    val lastError: String?,
    val firstFetchedAt: LocalDateTime,
    val lastFetchedAt: LocalDateTime,
    val createdAt: LocalDateTime = firstFetchedAt,
    val updatedAt: LocalDateTime = lastFetchedAt,
)

data class ExternalProductDocumentResponse(
    val id: Long?,
    val shopCode: String,
    val salesPlatform: SalesPlatform,
    val adapterName: String,
    val externalProductId: String,
    val statusHint: String?,
    val rawPayload: String,
    val payloadHash: String,
    val projectionStatus: DocumentProjectionStatus,
    val mapperVersion: Int,
    val mappedSkuCount: Int,
    val replayCount: Int,
    val lastReplayedAt: LocalDateTime?,
    val lastError: String?,
    val firstFetchedAt: LocalDateTime,
    val lastFetchedAt: LocalDateTime,
    val createdAt: LocalDateTime = firstFetchedAt,
    val updatedAt: LocalDateTime = lastFetchedAt,
)

data class ReplayRequest(
    val forceReplay: Boolean = true,
)

data class BatchReplayRequest(
    val shopCode: String? = null,
    val salesPlatform: SalesPlatform? = null,
    val status: DocumentProjectionStatus? = null,
    val externalId: String? = null,
    val fetchedFrom: LocalDateTime? = null,
    val fetchedTo: LocalDateTime? = null,
    val forceReplay: Boolean = true,
    val limit: Int = 200,
)

data class ReplayResultResponse(
    val matched: Int,
    val published: Int,
    val skipped: Int,
    val failed: Int,
)

data class AdapterCapabilityResponse(
    val adapterName: String,
    val capability: String,
    val platform: SalesPlatform,
    val shopCode: String?,
    val enabled: Boolean,
)
