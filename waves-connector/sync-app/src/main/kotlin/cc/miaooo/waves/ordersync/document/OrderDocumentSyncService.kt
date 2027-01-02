package cc.miaooo.waves.ordersync.document

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.PlatformOrderItemPayload
import cc.miaooo.waves.common.event.PlatformOrderPayload
import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.ordersync.document.dto.BatchReplayRequest
import cc.miaooo.waves.ordersync.document.dto.ExternalOrderDocumentResponse
import cc.miaooo.waves.ordersync.document.dto.ReplayResultResponse
import cc.miaooo.waves.ordersync.document.entity.ExternalOrderDocument
import cc.miaooo.waves.ordersync.document.repository.ExternalOrderDocumentRepository
import cc.miaooo.waves.ordersync.spi.CursorRecord
import cc.miaooo.waves.ordersync.spi.MultiShopOrderPuller
import cc.miaooo.waves.ordersync.spi.OrderMapResult
import cc.miaooo.waves.ordersync.spi.PlatformOrderPuller
import cc.miaooo.waves.ordersync.spi.SyncCursor
import cc.miaooo.waves.ordersync.spi.SyncCursorStore
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime

/**
 * 外部订单原始文档留存（PostgreSQL `JSONB`）、单线程单事务投影与离线重放服务。
 */
@Service
@Transactional
class OrderDocumentSyncService(
    private val documentRepository: ExternalOrderDocumentRepository,
    private val cursorStore: SyncCursorStore,
    private val eventPublisher: EventPublisher,
    private val orderPullers: List<PlatformOrderPuller>,
    private val clock: Clock = Clock.systemDefaultZone(),
) {

    @Autowired
    constructor(
        documentRepository: ExternalOrderDocumentRepository,
        cursorStore: SyncCursorStore,
        eventPublisher: EventPublisher,
        orderPullers: List<PlatformOrderPuller>,
    ) : this(documentRepository, cursorStore, eventPublisher, orderPullers, Clock.systemDefaultZone())

    private val log = LoggerFactory.getLogger(javaClass)

    fun syncOnce(puller: PlatformOrderPuller, limit: Int = 50): Int =
        syncOnceForShop(puller, puller.shopCode, limit)

    fun syncOnceForShop(puller: PlatformOrderPuller, shopCode: String, limit: Int = 50): Int {
        val normalizedShop = shopCode.trim().uppercase()
        val adapterKey = if (puller is MultiShopOrderPuller) puller.adapterKeyFor(normalizedShop) else puller.adapterKey
        val existingCursor = cursorStore.findByAdapterKey(adapterKey)
        val cursor = SyncCursor(
            timestamp = existingCursor?.cursorTimestamp?.let { runCatching { Instant.parse(it) }.getOrNull() },
            lastId = existingCursor?.lastOrderId,
        )
        val batch = if (puller is MultiShopOrderPuller) {
            puller.pullOrders(normalizedShop, cursor, limit)
        } else {
            puller.pullOrders(cursor, limit)
        }
        if (batch.documents.isEmpty()) {
            return 0
        }

        val now = LocalDateTime.now(clock)
        var published = 0
        for (raw in batch.documents) {
            val hash = PayloadHashUtils.sha256Hex(raw.rawPayloadJson)
            val existing = documentRepository.findByShopCodeAndExternalOrderId(normalizedShop, raw.externalOrderId)
            val unchangedPublished = existing != null &&
                existing.payloadHash == hash &&
                existing.projectionStatus == DocumentProjectionStatus.PUBLISHED

            val doc = existing ?: ExternalOrderDocument().apply {
                this.shopCode = normalizedShop
                this.salesPlatform = puller.platform
                this.externalOrderId = raw.externalOrderId
                this.firstFetchedAt = now
            }
            doc.adapterName = puller.adapterName
            doc.externalCreatedAt = raw.externalCreatedAt?.let { LocalDateTime.ofInstant(it, clock.zone) }
            doc.externalUpdatedAt = raw.externalUpdatedAt?.let { LocalDateTime.ofInstant(it, clock.zone) }
            doc.statusHint = raw.statusHint
            doc.paymentStatusHint = raw.paymentStatusHint
            doc.rawPayload = raw.rawPayloadJson
            doc.payloadHash = hash
            doc.lastFetchedAt = now

            if (unchangedPublished) {
                documentRepository.save(doc)
                continue
            }

            val savedDoc = documentRepository.save(doc)
            if (projectAndPublish(savedDoc, puller, isReplay = false, now = now)) {
                published++
            }
        }

        val next = batch.nextCursor
        if (next?.timestamp != null) {
            val existingTs = existingCursor?.cursorTimestamp?.let { runCatching { Instant.parse(it) }.getOrNull() }
            if (existingTs == null || !next.timestamp!!.isBefore(existingTs)) {
                cursorStore.save(
                    CursorRecord(
                        adapterKey = adapterKey,
                        salesPlatform = puller.platform,
                        shopCode = normalizedShop,
                        cursorTimestamp = next.timestamp.toString(),
                        lastOrderId = next.lastId,
                    ),
                )
            }
        }
        return published
    }

    fun replayById(id: Long, forceReplay: Boolean = true): ExternalOrderDocumentResponse {
        val doc = documentRepository.findById(id)
            ?: throw BusinessException(BusinessException.SYNC_DOCUMENT_NOT_FOUND, "外部订单原始文档不存在: $id")
        if (!forceReplay && doc.projectionStatus == DocumentProjectionStatus.PUBLISHED) {
            return toResponse(doc)
        }
        val puller = orderPullers.firstOrNull { it.supports(doc.salesPlatform, doc.shopCode) }
            ?: throw BusinessException(
                BusinessException.SYNC_ADAPTER_NOT_FOUND,
                "未找到支持重放的订单拉取器: platform=${doc.salesPlatform}, shop=${doc.shopCode}",
            )
        projectAndPublish(doc, puller, isReplay = true, now = LocalDateTime.now(clock))
        return toResponse(doc)
    }

    fun replayBatch(request: BatchReplayRequest): ReplayResultResponse {
        val pageSize = request.limit.coerceIn(1, 500)
        val candidates = documentRepository.search(
            shopCode = request.shopCode,
            salesPlatform = request.salesPlatform,
            status = request.status,
            externalOrderId = request.externalId,
            fetchedFrom = request.fetchedFrom,
            fetchedTo = request.fetchedTo,
            pageable = PageRequest.of(0, pageSize),
        ).content

        var published = 0
        var skipped = 0
        var failed = 0
        val now = LocalDateTime.now(clock)

        for (doc in candidates) {
            if (!request.forceReplay && doc.projectionStatus == DocumentProjectionStatus.PUBLISHED) {
                skipped++
                continue
            }
            val puller = orderPullers.firstOrNull { it.supports(doc.salesPlatform, doc.shopCode) }
            if (puller == null) {
                failed++
                doc.lastError = "未找到支持重放的订单拉取器: platform=${doc.salesPlatform}, shop=${doc.shopCode}"
                documentRepository.save(doc)
                continue
            }
            projectAndPublish(doc, puller, isReplay = true, now = now)
            when (doc.projectionStatus) {
                DocumentProjectionStatus.PUBLISHED -> published++
                DocumentProjectionStatus.SKIPPED -> skipped++
                else -> failed++
            }
        }
        return ReplayResultResponse(matched = candidates.size, published = published, skipped = skipped, failed = failed)
    }

    @Transactional(readOnly = true)
    fun list(
        shopCode: String?,
        salesPlatform: SalesPlatform?,
        status: DocumentProjectionStatus?,
        externalOrderId: String?,
        fetchedFrom: LocalDateTime?,
        fetchedTo: LocalDateTime?,
        pageable: Pageable,
    ): PageResponse<ExternalOrderDocumentResponse> =
        documentRepository.search(shopCode, salesPlatform, status, externalOrderId, fetchedFrom, fetchedTo, pageable)
            .toResponse(::toResponse)

    @Transactional(readOnly = true)
    fun getById(id: Long): ExternalOrderDocumentResponse =
        documentRepository.findById(id)?.let(::toResponse)
            ?: throw BusinessException(BusinessException.SYNC_DOCUMENT_NOT_FOUND, "外部订单原始文档不存在: $id")

    private fun projectAndPublish(
        doc: ExternalOrderDocument,
        puller: PlatformOrderPuller,
        isReplay: Boolean,
        now: LocalDateTime,
    ): Boolean {
        doc.mapperVersion = puller.mapperVersion
        if (isReplay) {
            doc.replayCount += 1
            doc.lastReplayedAt = now
        }
        val mapped = runCatching { puller.mapDocument(doc.shopCode, doc.rawPayload) }
        if (mapped.isFailure) {
            val err = mapped.exceptionOrNull()?.message ?: "unknown mapping error"
            log.warn("order doc mapping failed (id={}, extId={}): {}", doc.id, doc.externalOrderId, err)
            doc.projectionStatus = DocumentProjectionStatus.FAILED
            doc.lastError = err
            documentRepository.save(doc)
            return false
        }
        return when (val result = mapped.getOrThrow()) {
            is OrderMapResult.Skipped -> {
                doc.projectionStatus = DocumentProjectionStatus.SKIPPED
                doc.lastError = result.reason
                documentRepository.save(doc)
                false
            }
            is OrderMapResult.Mapped -> {
                val o = result.order
                val event = PlatformOrderReceived(
                    aggregateId = o.platformOrderNo,
                    payload = PlatformOrderPayload(
                        salesOrderCode = o.salesOrderCode,
                        platformOrderNo = o.platformOrderNo,
                        salesPlatform = o.salesPlatform,
                        items = o.items.map {
                            PlatformOrderItemPayload(
                                platformSku = it.platformSku,
                                quantity = it.quantity,
                                unitPrice = it.unitPrice,
                            )
                        },
                        placedAt = o.placedAt,
                        shopCode = o.shopCode,
                    ),
                )
                eventPublisher.publish(event)
                doc.projectionStatus = DocumentProjectionStatus.PUBLISHED
                doc.mappedOrderCode = o.salesOrderCode
                doc.targetEventId = event.eventId
                doc.lastError = null
                documentRepository.save(doc)
                true
            }
        }
    }

    private fun toResponse(doc: ExternalOrderDocument) = ExternalOrderDocumentResponse(
        id = doc.id,
        shopCode = doc.shopCode,
        salesPlatform = doc.salesPlatform,
        adapterName = doc.adapterName,
        externalOrderId = doc.externalOrderId,
        statusHint = doc.statusHint,
        paymentStatusHint = doc.paymentStatusHint,
        rawPayload = doc.rawPayload,
        payloadHash = doc.payloadHash,
        projectionStatus = doc.projectionStatus,
        mapperVersion = doc.mapperVersion,
        mappedOrderCode = doc.mappedOrderCode,
        targetEventId = doc.targetEventId,
        replayCount = doc.replayCount,
        lastReplayedAt = doc.lastReplayedAt,
        lastError = doc.lastError,
        firstFetchedAt = doc.firstFetchedAt,
        lastFetchedAt = doc.lastFetchedAt,
        createdAt = doc.createdAt,
        updatedAt = doc.updatedAt,
    )
}
