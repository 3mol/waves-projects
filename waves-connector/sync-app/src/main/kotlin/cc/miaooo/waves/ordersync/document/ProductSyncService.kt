package cc.miaooo.waves.ordersync.document

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.PlatformProductSynced
import cc.miaooo.waves.common.event.PlatformProductSyncedPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.ordersync.document.dto.BatchReplayRequest
import cc.miaooo.waves.ordersync.document.dto.ExternalProductDocumentResponse
import cc.miaooo.waves.ordersync.document.dto.ReplayResultResponse
import cc.miaooo.waves.ordersync.document.entity.ExternalProductDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductSkuIndex
import cc.miaooo.waves.ordersync.document.repository.ExternalProductDocumentRepository
import cc.miaooo.waves.ordersync.document.repository.ExternalProductSkuIndexRepository
import cc.miaooo.waves.ordersync.spi.CursorRecord
import cc.miaooo.waves.ordersync.spi.MultiShopProductPuller
import cc.miaooo.waves.ordersync.spi.PlatformProductPuller
import cc.miaooo.waves.ordersync.spi.RawExternalProduct
import cc.miaooo.waves.ordersync.spi.SyncCursor
import cc.miaooo.waves.ordersync.spi.SyncCursorStore
import cc.miaooo.waves.ordersync.spi.isEnabledForShop
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap

/**
 * 外部商品原始文档留存（PostgreSQL `JSONB`）、SKU 库存元数据索引（热路径直推）、
 * 60s 冷却防抖按需补拉与离线重放服务。
 */
@Service
@Transactional
class ProductSyncService(
    private val documentRepository: ExternalProductDocumentRepository,
    private val skuIndexRepository: ExternalProductSkuIndexRepository,
    private val cursorStore: SyncCursorStore,
    private val eventPublisher: EventPublisher,
    private val productPullers: List<PlatformProductPuller>,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val cooldownDuration: Duration = Duration.ofSeconds(60),
) {

    @Autowired
    constructor(
        documentRepository: ExternalProductDocumentRepository,
        skuIndexRepository: ExternalProductSkuIndexRepository,
        cursorStore: SyncCursorStore,
        eventPublisher: EventPublisher,
        productPullers: List<PlatformProductPuller>,
    ) : this(
        documentRepository,
        skuIndexRepository,
        cursorStore,
        eventPublisher,
        productPullers,
        Clock.systemDefaultZone(),
        Duration.ofSeconds(60),
    )

    private val log = LoggerFactory.getLogger(javaClass)
    private val skuCooldownMap = ConcurrentHashMap<String, Instant>()

    fun syncOnce(puller: PlatformProductPuller, limit: Int = 50): Int =
        syncOnceForShop(puller, puller.shopCode, limit)

    fun syncOnceForShop(puller: PlatformProductPuller, shopCode: String, limit: Int = 50): Int {
        val normalizedShop = shopCode.trim().uppercase()
        val adapterKey = if (puller is MultiShopProductPuller) puller.adapterKeyFor(normalizedShop) else puller.adapterKey
        val existingCursor = cursorStore.findByAdapterKey(adapterKey)
        val cursor = SyncCursor(
            timestamp = existingCursor?.cursorTimestamp?.let { runCatching { Instant.parse(it) }.getOrNull() },
            lastId = existingCursor?.lastOrderId,
        )
        val batch = if (puller is MultiShopProductPuller) {
            puller.pullProducts(normalizedShop, cursor, limit)
        } else {
            puller.pullProducts(cursor, limit)
        }
        if (batch.documents.isEmpty()) {
            return 0
        }

        val published = ingestDocuments(puller, normalizedShop, batch.documents)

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

    /**
     * 消费 `SalesOrderSkuMissing` 触发的按需补拉（按 `(shopCode, platformSku)` 60s 冷却防抖，防 429 限流风暴）。
     */
    fun pullOnDemandBySkus(shopCode: String, salesPlatform: SalesPlatform, skus: Collection<String>): Int {
        val normalizedShop = shopCode.trim().uppercase()
        val puller = productPullers.firstOrNull { it.isEnabledForShop(salesPlatform, normalizedShop) }
            ?: run {
                log.debug("no enabled product puller for on-demand sku sync: platform={}, shop={}", salesPlatform, normalizedShop)
                return 0
            }

        val nowInstant = clock.instant()
        val allowedSkus = skus.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .filter { sku ->
                val key = "$normalizedShop:$sku"
                var accepted = false
                skuCooldownMap.compute(key) { _, last ->
                    if (last == null || !nowInstant.isBefore(last.plus(cooldownDuration))) {
                        accepted = true
                        nowInstant
                    } else {
                        last
                    }
                }
                accepted
            }
            .toSet()

        if (allowedSkus.isEmpty()) {
            return 0
        }
        val rawDocs = if (puller is MultiShopProductPuller) {
            puller.pullProductsBySkus(normalizedShop, allowedSkus)
        } else {
            puller.pullProductsBySkus(allowedSkus)
        }
        if (rawDocs.isEmpty()) {
            return 0
        }
        return ingestDocuments(puller, normalizedShop, rawDocs)
    }

    fun replayById(id: Long, forceReplay: Boolean = true): ExternalProductDocumentResponse {
        val doc = documentRepository.findById(id)
            ?: throw BusinessException(BusinessException.SYNC_DOCUMENT_NOT_FOUND, "外部商品原始文档不存在: $id")
        if (!forceReplay && doc.projectionStatus == DocumentProjectionStatus.PUBLISHED) {
            return toResponse(doc)
        }
        val puller = productPullers.firstOrNull { it.supports(doc.salesPlatform, doc.shopCode) }
            ?: throw BusinessException(
                BusinessException.SYNC_ADAPTER_NOT_FOUND,
                "未找到支持重放的商品拉取器: platform=${doc.salesPlatform}, shop=${doc.shopCode}",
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
            externalProductId = request.externalId,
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
            val puller = productPullers.firstOrNull { it.supports(doc.salesPlatform, doc.shopCode) }
            if (puller == null) {
                failed++
                doc.lastError = "未找到支持重放的商品拉取器: platform=${doc.salesPlatform}, shop=${doc.shopCode}"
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
        externalProductId: String?,
        fetchedFrom: LocalDateTime?,
        fetchedTo: LocalDateTime?,
        pageable: Pageable,
    ): PageResponse<ExternalProductDocumentResponse> =
        documentRepository.search(shopCode, salesPlatform, status, externalProductId, fetchedFrom, fetchedTo, pageable)
            .toResponse(::toResponse)

    @Transactional(readOnly = true)
    fun getById(id: Long): ExternalProductDocumentResponse =
        documentRepository.findById(id)?.let(::toResponse)
            ?: throw BusinessException(BusinessException.SYNC_DOCUMENT_NOT_FOUND, "外部商品原始文档不存在: $id")

    private fun ingestDocuments(
        puller: PlatformProductPuller,
        shopCode: String,
        documents: List<RawExternalProduct>,
    ): Int {
        val now = LocalDateTime.now(clock)
        var published = 0
        val shop = shopCode.trim().uppercase()
        for (raw in documents) {
            val hash = PayloadHashUtils.sha256Hex(raw.rawPayloadJson)
            val existing = documentRepository.findByShopCodeAndExternalProductId(shop, raw.externalProductId)
            val unchangedPublished = existing != null &&
                existing.payloadHash == hash &&
                existing.projectionStatus == DocumentProjectionStatus.PUBLISHED

            val doc = existing ?: ExternalProductDocument().apply {
                this.shopCode = shop
                this.salesPlatform = puller.platform
                this.externalProductId = raw.externalProductId
                this.firstFetchedAt = now
            }
            doc.adapterName = puller.adapterName
            doc.externalUpdatedAt = raw.externalUpdatedAt?.let { LocalDateTime.ofInstant(it, clock.zone) }
            doc.statusHint = raw.statusHint
            doc.rawPayload = raw.rawPayloadJson
            doc.payloadHash = hash
            doc.lastFetchedAt = now

            if (unchangedPublished) {
                documentRepository.save(doc)
                continue
            }

            val savedDoc = documentRepository.save(doc)
            published += projectAndPublish(savedDoc, puller, isReplay = false, now = now)
        }
        return published
    }

    private fun projectAndPublish(
        doc: ExternalProductDocument,
        puller: PlatformProductPuller,
        isReplay: Boolean,
        now: LocalDateTime,
    ): Int {
        doc.mapperVersion = puller.mapperVersion
        if (isReplay) {
            doc.replayCount += 1
            doc.lastReplayedAt = now
        }
        val mapped = runCatching { puller.mapDocument(doc.shopCode, doc.rawPayload) }
        if (mapped.isFailure) {
            val err = mapped.exceptionOrNull()?.message ?: "unknown product mapping error"
            log.warn("product doc mapping failed (id={}, extId={}): {}", doc.id, doc.externalProductId, err)
            doc.projectionStatus = DocumentProjectionStatus.FAILED
            doc.lastError = err
            documentRepository.save(doc)
            return 0
        }
        val products = mapped.getOrThrow()
        if (products.isEmpty()) {
            doc.projectionStatus = DocumentProjectionStatus.SKIPPED
            doc.mappedSkuCount = 0
            doc.lastError = "商品无有效 SKU 变体"
            documentRepository.save(doc)
            return 0
        }

        for (p in products) {
            val skuIdx = skuIndexRepository.findByShopCodeAndPlatformSku(p.shopCode, p.platformSku)
                ?: ExternalProductSkuIndex().apply {
                    this.shopCode = p.shopCode
                    this.platformSku = p.platformSku
                }
            skuIdx.salesPlatform = p.salesPlatform
            skuIdx.externalProductId = p.externalProductId
            skuIdx.externalVariantId = p.externalVariantId
            skuIdx.inventorySyncMeta = p.externalInventoryMetaJson.ifBlank { "{}" }
            skuIdx.sourceDocumentId = doc.id
            skuIndexRepository.save(skuIdx)

            eventPublisher.publish(
                PlatformProductSynced(
                    aggregateId = "${p.shopCode}:${p.platformSku}",
                    payload = PlatformProductSyncedPayload(
                        shopCode = p.shopCode,
                        salesPlatform = p.salesPlatform,
                        externalProductId = p.externalProductId,
                        externalVariantId = p.externalVariantId,
                        platformSku = p.platformSku,
                        title = p.title,
                        variantTitle = p.variantTitle,
                        externalStatus = p.status,
                        currencyCode = p.currencyCode,
                        listPrice = p.listPrice,
                        sourceDocumentId = doc.id,
                    ),
                ),
            )
        }
        doc.projectionStatus = DocumentProjectionStatus.PUBLISHED
        doc.mappedSkuCount = products.size
        doc.lastError = null
        documentRepository.save(doc)
        return products.size
    }

    private fun toResponse(doc: ExternalProductDocument) = ExternalProductDocumentResponse(
        id = doc.id,
        shopCode = doc.shopCode,
        salesPlatform = doc.salesPlatform,
        adapterName = doc.adapterName,
        externalProductId = doc.externalProductId,
        statusHint = doc.statusHint,
        rawPayload = doc.rawPayload,
        payloadHash = doc.payloadHash,
        projectionStatus = doc.projectionStatus,
        mapperVersion = doc.mapperVersion,
        mappedSkuCount = doc.mappedSkuCount,
        replayCount = doc.replayCount,
        lastReplayedAt = doc.lastReplayedAt,
        lastError = doc.lastError,
        firstFetchedAt = doc.firstFetchedAt,
        lastFetchedAt = doc.lastFetchedAt,
        createdAt = doc.createdAt,
        updatedAt = doc.updatedAt,
    )
}
