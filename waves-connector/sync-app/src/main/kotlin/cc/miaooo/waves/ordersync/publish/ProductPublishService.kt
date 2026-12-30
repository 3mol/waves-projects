package cc.miaooo.waves.ordersync.publish

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.PublishAction
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.GoodsPublishCompleted
import cc.miaooo.waves.common.event.GoodsPublishCompletedPayload
import cc.miaooo.waves.common.event.GoodsPublishRequested
import cc.miaooo.waves.common.event.GoodsPublishRequestedPayload
import cc.miaooo.waves.common.event.PublishStepLog
import cc.miaooo.waves.common.event.PublishVariantResultPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.ordersync.document.DocumentProjectionStatus
import cc.miaooo.waves.ordersync.document.PayloadHashUtils
import cc.miaooo.waves.ordersync.document.entity.ExternalProductDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductSkuIndex
import cc.miaooo.waves.ordersync.document.repository.ExternalProductDocumentRepository
import cc.miaooo.waves.ordersync.document.repository.ExternalProductSkuIndexRepository
import cc.miaooo.waves.ordersync.publish.dto.ProductPublishRecordResponse
import cc.miaooo.waves.ordersync.publish.dto.PublishMetadataResponse
import cc.miaooo.waves.ordersync.publish.entity.ProductPublishRecord
import cc.miaooo.waves.ordersync.publish.repository.ProductPublishRecordRepository
import cc.miaooo.waves.ordersync.spi.PlatformIntegrationException
import cc.miaooo.waves.ordersync.spi.PlatformProductPushException
import cc.miaooo.waves.ordersync.spi.PlatformProductPusher
import cc.miaooo.waves.ordersync.spi.ProductPushReceipt
import cc.miaooo.waves.ordersync.spi.PushProductCommand
import cc.miaooo.waves.ordersync.spi.UnpublishProductCommand
import cc.miaooo.waves.ordersync.spi.isEnabledForShop
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Tags
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime

@Service
@Transactional(noRollbackFor = [PlatformIntegrationException::class])
class ProductPublishService(
    private val recordRepository: ProductPublishRecordRepository,
    private val documentRepository: ExternalProductDocumentRepository,
    private val skuIndexRepository: ExternalProductSkuIndexRepository,
    private val eventPublisher: EventPublisher,
    private val productPushers: List<PlatformProductPusher>,
    private val meterRegistry: MeterRegistry? = null,
    private val objectMapper: ObjectMapper = jacksonObjectMapper(),
    private val clock: Clock = Clock.systemDefaultZone(),
) {

    @Autowired
    constructor(
        recordRepository: ProductPublishRecordRepository,
        documentRepository: ExternalProductDocumentRepository,
        skuIndexRepository: ExternalProductSkuIndexRepository,
        eventPublisher: EventPublisher,
        productPushers: List<PlatformProductPusher>,
        meterRegistry: MeterRegistry?,
    ) : this(
        recordRepository = recordRepository,
        documentRepository = documentRepository,
        skuIndexRepository = skuIndexRepository,
        eventPublisher = eventPublisher,
        productPushers = productPushers,
        meterRegistry = meterRegistry,
        objectMapper = jacksonObjectMapper(),
        clock = Clock.systemDefaultZone(),
    )

    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional(readOnly = true)
    fun fetchPublishMetadata(
        shopCode: String,
        salesPlatform: SalesPlatform? = null,
        refresh: Boolean = false,
    ): PublishMetadataResponse {
        val normalizedShop = shopCode.trim().uppercase()
        val pusher = productPushers.firstOrNull { p ->
            (salesPlatform == null || p.platform == salesPlatform) &&
                p.supports(p.platform, normalizedShop)
        }
        if (pusher == null) {
            return PublishMetadataResponse(
                shopCode = normalizedShop,
                salesPlatform = salesPlatform,
                adapterName = "NONE",
                adapterEnabled = false,
                reachable = false,
                errorMessage = "未找到店铺 $normalizedShop 对应的商品刊登适配器",
                fetchedAt = clock.instant(),
            )
        }
        if (!pusher.isEnabledForShop(pusher.platform, normalizedShop)) {
            return PublishMetadataResponse(
                shopCode = normalizedShop,
                salesPlatform = pusher.platform,
                adapterName = pusher.adapterName,
                adapterEnabled = false,
                reachable = false,
                errorMessage = "店铺 $normalizedShop 的商品刊登适配器未启用或未授权",
                fetchedAt = clock.instant(),
            )
        }
        val meta = pusher.fetchPublishMetadata(normalizedShop, forceRefresh = refresh)
        return PublishMetadataResponse(
            shopCode = meta.shopCode,
            salesPlatform = meta.salesPlatform,
            adapterName = meta.adapterName,
            adapterEnabled = true,
            reachable = meta.reachable,
            errorMessage = meta.errorMessage,
            salesChannels = meta.salesChannels,
            shippingProfiles = meta.shippingProfiles,
            regions = meta.regions,
            supportedCurrencies = meta.supportedCurrencies,
            stockLocations = meta.stockLocations,
            categories = meta.categories,
            fetchedAt = meta.fetchedAt,
        )
    }

    fun handlePublishRequested(event: GoodsPublishRequested): ProductPublishRecordStatus {
        val p = event.payload
        val requestId = p.publishRequestId.trim()
        val existing = recordRepository.findByPublishRequestId(requestId)
        if (existing != null && existing.status in TERMINAL_STATUSES) {
            log.debug("商品刊登请求已处于终态，幂等跳过: requestId={}, status={}", requestId, existing.status)
            return existing.status
        }

        val shopCode = p.shopCode.trim().uppercase()
        val record = existing ?: ProductPublishRecord().apply {
            this.publishRequestId = requestId
        }
        record.listingId = p.listingId
        record.spuCode = p.spuCode
        record.shopCode = shopCode
        record.salesPlatform = p.salesPlatform
        record.action = p.action
        record.requestSnapshotJson = objectMapper.writeValueAsString(p)

        return executePublish(record, p, throwOnRetryable = true)
    }

    fun retryByRequestId(publishRequestId: String): ProductPublishRecordResponse {
        val record = recordRepository.findByPublishRequestId(publishRequestId.trim())
            ?: throw BusinessException(
                BusinessException.SYNC_WRITEBACK_NOT_FOUND,
                "未找到商品刊登回写台账: $publishRequestId",
            )
        if (record.status == ProductPublishRecordStatus.SUCCESS) {
            return toResponse(record)
        }
        val payload = deserializePayload(record.requestSnapshotJson)
            ?: throw BusinessException(
                BusinessException.SYNC_WRITEBACK_STATUS_INVALID,
                "刊登请求快照损坏，无法重试: $publishRequestId",
            )
        record.retryCount += 1
        executePublish(record, payload, throwOnRetryable = false)
        return toResponse(record)
    }

    @Transactional(readOnly = true)
    fun list(
        shopCode: String?,
        spuCode: String?,
        status: ProductPublishRecordStatus?,
        pageable: Pageable,
    ): PageResponse<ProductPublishRecordResponse> =
        recordRepository.search(shopCode, spuCode, status, pageable).toResponse(::toResponse)

    private fun executePublish(
        record: ProductPublishRecord,
        payload: GoodsPublishRequestedPayload,
        throwOnRetryable: Boolean,
    ): ProductPublishRecordStatus {
        val now = LocalDateTime.now(clock)
        record.lastAttemptedAt = now

        val pusher = productPushers.firstOrNull {
            it.isEnabledForShop(record.salesPlatform, record.shopCode)
        }
        if (pusher == null) {
            val msg = "平台 ${record.salesPlatform.name}（店铺 ${record.shopCode}）暂无启用的商品刊登适配器"
            val logs = listOf(PublishStepLog("match_adapter", "匹配刊登适配器", "FAILED", detail = msg))
            record.status = ProductPublishRecordStatus.SKIPPED_UNSUPPORTED
            record.adapterName = "NONE"
            record.errorCode = "ADAPTER_NOT_ENABLED"
            record.lastError = msg
            record.stepLogsJson = objectMapper.writeValueAsString(logs)
            recordRepository.save(record)
            publishCompleted(
                payload = payload,
                success = false,
                externalProductId = record.externalProductId,
                variantResults = emptyList(),
                errorCode = "ADAPTER_NOT_ENABLED",
                errorSummary = msg,
                retryable = false,
                stepLogs = logs,
                finishedAt = now,
            )
            recordMetrics(record.salesPlatform, record.action, ProductPublishRecordStatus.SKIPPED_UNSUPPORTED, null)
            return ProductPublishRecordStatus.SKIPPED_UNSUPPORTED
        }

        val startNanos = System.nanoTime()
        return try {
            val receipt = when (payload.action) {
                PublishAction.CREATE_OR_UPDATE -> pusher.pushProduct(
                    PushProductCommand(
                        publishRequestId = payload.publishRequestId,
                        listingId = payload.listingId,
                        spuCode = payload.spuCode,
                        shopCode = record.shopCode,
                        salesPlatform = payload.salesPlatform,
                        targetStatus = payload.targetStatus,
                        existingExternalProductId = payload.existingExternalProductId,
                        title = payload.title,
                        subtitle = payload.subtitle,
                        handle = payload.handle,
                        description = payload.description,
                        thumbnailUrl = payload.thumbnailUrl,
                        imageUrls = payload.imageUrls,
                        options = payload.options,
                        channelConfig = payload.channelConfig,
                        variants = payload.variants,
                    ),
                )
                PublishAction.UNPUBLISH -> pusher.unpublishProduct(
                    UnpublishProductCommand(
                        publishRequestId = payload.publishRequestId,
                        listingId = payload.listingId,
                        spuCode = payload.spuCode,
                        shopCode = record.shopCode,
                        salesPlatform = payload.salesPlatform,
                        externalProductId = payload.existingExternalProductId ?: record.externalProductId,
                        handle = payload.handle,
                    ),
                )
            }

            syncProductDocumentAndIndex(record, receipt, now)

            record.adapterName = receipt.adapterName
            record.externalProductId = receipt.externalProductId
            record.status = ProductPublishRecordStatus.SUCCESS
            record.errorCode = null
            record.lastError = null
            record.stepLogsJson = objectMapper.writeValueAsString(receipt.stepLogs)
            recordRepository.save(record)

            val variantResults = receipt.variantMappings.map {
                PublishVariantResultPayload(
                    skuCode = it.skuCode,
                    platformSku = it.platformSku,
                    externalVariantId = it.externalVariantId,
                    variantTitle = it.variantTitle,
                )
            }
            publishCompleted(
                payload = payload,
                success = true,
                externalProductId = receipt.externalProductId,
                variantResults = variantResults,
                errorCode = null,
                errorSummary = null,
                retryable = false,
                stepLogs = receipt.stepLogs,
                finishedAt = LocalDateTime.now(clock),
            )
            recordMetrics(record.salesPlatform, record.action, ProductPublishRecordStatus.SUCCESS, startNanos)
            ProductPublishRecordStatus.SUCCESS
        } catch (ex: PlatformProductPushException) {
            record.adapterName = ex.adapterName
            record.status = ProductPublishRecordStatus.FAILED
            record.errorCode = ex.errorCode
            record.lastError = ex.errorSummary
            record.stepLogsJson = objectMapper.writeValueAsString(ex.stepLogs)
            recordRepository.save(record)
            publishCompleted(
                payload = payload,
                success = false,
                externalProductId = record.externalProductId,
                variantResults = emptyList(),
                errorCode = ex.errorCode,
                errorSummary = ex.errorSummary,
                retryable = ex.retryable,
                stepLogs = ex.stepLogs,
                finishedAt = LocalDateTime.now(clock),
            )
            recordMetrics(record.salesPlatform, record.action, ProductPublishRecordStatus.FAILED, startNanos)
            if (ex.retryable && throwOnRetryable) {
                throw ex
            }
            ProductPublishRecordStatus.FAILED
        } catch (ex: Exception) {
            val msg = ex.message?.takeIf { it.isNotBlank() } ?: "未知刊登异常"
            val logs = listOf(
                PublishStepLog(
                    step = "execute_publish",
                    label = "执行刊登",
                    status = "FAILED",
                    detail = msg,
                ),
            )
            record.adapterName = pusher.adapterName
            record.status = ProductPublishRecordStatus.FAILED
            record.errorCode = "UNEXPECTED_ERROR"
            record.lastError = msg
            record.stepLogsJson = objectMapper.writeValueAsString(logs)
            recordRepository.save(record)
            publishCompleted(
                payload = payload,
                success = false,
                externalProductId = record.externalProductId,
                variantResults = emptyList(),
                errorCode = "UNEXPECTED_ERROR",
                errorSummary = msg,
                retryable = true,
                stepLogs = logs,
                finishedAt = LocalDateTime.now(clock),
            )
            recordMetrics(record.salesPlatform, record.action, ProductPublishRecordStatus.FAILED, startNanos)
            if (throwOnRetryable) {
                throw PlatformProductPushException(
                    adapterName = pusher.adapterName,
                    errorCode = "UNEXPECTED_ERROR",
                    errorSummary = msg,
                    retryable = true,
                    stepLogs = logs,
                    cause = ex,
                )
            }
            ProductPublishRecordStatus.FAILED
        }
    }

    /**
     * 同事务写入 `external_product_document`（`PUBLISHED` + SHA-256 hash，防拉取器回环）
     * 与 `external_product_sku_index`（确保紧随其后的首次库存上报命中热路径零 GET）。
     */
    private fun syncProductDocumentAndIndex(
        record: ProductPublishRecord,
        receipt: ProductPushReceipt,
        now: LocalDateTime,
    ) {
        val rawJson = receipt.rawProductJson?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val existingDoc = documentRepository.findByShopCodeAndExternalProductId(
            record.shopCode,
            receipt.externalProductId,
        )
        val doc = existingDoc ?: ExternalProductDocument().apply {
            this.shopCode = record.shopCode
            this.salesPlatform = record.salesPlatform
            this.externalProductId = receipt.externalProductId
            this.firstFetchedAt = now
        }
        doc.adapterName = receipt.adapterName
        doc.externalUpdatedAt = receipt.externalUpdatedAt?.let { LocalDateTime.ofInstant(it, clock.zone) }
        doc.statusHint = receipt.externalStatus
        doc.rawPayload = rawJson
        doc.payloadHash = PayloadHashUtils.sha256Hex(rawJson)
        doc.projectionStatus = DocumentProjectionStatus.PUBLISHED
        doc.mappedSkuCount = receipt.variantMappings.size
        doc.lastError = null
        doc.lastFetchedAt = now
        val savedDoc = documentRepository.save(doc)

        for (mapping in receipt.variantMappings) {
            val skuIdx = skuIndexRepository.findByShopCodeAndPlatformSku(record.shopCode, mapping.platformSku)
                ?: ExternalProductSkuIndex().apply {
                    this.shopCode = record.shopCode
                    this.platformSku = mapping.platformSku
                }
            skuIdx.salesPlatform = record.salesPlatform
            skuIdx.externalProductId = receipt.externalProductId
            skuIdx.externalVariantId = mapping.externalVariantId
            skuIdx.inventorySyncMeta = mapping.inventoryMetaJson.ifBlank { "{}" }
            skuIdx.sourceDocumentId = savedDoc.id
            skuIndexRepository.save(skuIdx)
        }
    }

    private fun publishCompleted(
        payload: GoodsPublishRequestedPayload,
        success: Boolean,
        externalProductId: String?,
        variantResults: List<PublishVariantResultPayload>,
        errorCode: String?,
        errorSummary: String?,
        retryable: Boolean,
        stepLogs: List<PublishStepLog>,
        finishedAt: LocalDateTime,
    ) {
        val shopCode = payload.shopCode.trim().uppercase()
        eventPublisher.publish(
            GoodsPublishCompleted(
                aggregateId = "$shopCode:${payload.spuCode}",
                payload = GoodsPublishCompletedPayload(
                    publishRequestId = payload.publishRequestId,
                    listingId = payload.listingId,
                    spuCode = payload.spuCode,
                    shopCode = shopCode,
                    action = payload.action,
                    success = success,
                    externalProductId = externalProductId,
                    variantResults = variantResults,
                    errorCode = errorCode,
                    errorSummary = errorSummary,
                    retryable = retryable,
                    stepLogs = stepLogs,
                    finishedAt = finishedAt,
                ),
            ),
        )
    }

    private fun deserializePayload(json: String): GoodsPublishRequestedPayload? =
        if (json.isBlank()) {
            null
        } else {
            runCatching { objectMapper.readValue(json, GoodsPublishRequestedPayload::class.java) }.getOrNull()
        }

    private fun deserializeStepLogs(json: String): List<PublishStepLog> =
        if (json.isBlank()) {
            emptyList()
        } else {
            runCatching {
                objectMapper.readValue(json, object : TypeReference<List<PublishStepLog>>() {})
            }.getOrDefault(emptyList())
        }

    private fun recordMetrics(
        platform: SalesPlatform,
        action: PublishAction,
        status: ProductPublishRecordStatus,
        startNanos: Long?,
    ) {
        val registry = meterRegistry ?: return
        registry.counter(
            "waves_channel_product_publish_total",
            Tags.of("platform", platform.name, "action", action.name, "status", status.name),
        ).increment()
        if (startNanos != null) {
            registry.timer(
                "waves_channel_product_publish_duration",
                Tags.of("platform", platform.name, "action", action.name),
            ).record(Duration.ofNanos(System.nanoTime() - startNanos))
        }
    }

    private fun toResponse(record: ProductPublishRecord) = ProductPublishRecordResponse(
        id = record.id,
        publishRequestId = record.publishRequestId,
        listingId = record.listingId,
        spuCode = record.spuCode,
        shopCode = record.shopCode,
        salesPlatform = record.salesPlatform,
        action = record.action,
        status = record.status,
        adapterName = record.adapterName,
        externalProductId = record.externalProductId,
        errorCode = record.errorCode,
        lastError = record.lastError,
        stepLogs = deserializeStepLogs(record.stepLogsJson),
        retryCount = record.retryCount,
        lastAttemptedAt = record.lastAttemptedAt,
        createdAt = record.createdAt,
        updatedAt = record.updatedAt,
    )

    companion object {
        private val TERMINAL_STATUSES = setOf(
            ProductPublishRecordStatus.SUCCESS,
            ProductPublishRecordStatus.SKIPPED_UNSUPPORTED,
        )
    }
}
