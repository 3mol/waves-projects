package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.InventoryClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import cc.miaooo.waves.purchase.config.PurchaseDraftPoolProperties
import cc.miaooo.waves.purchase.dto.AddSkusToDraftPoolRequest
import cc.miaooo.waves.purchase.dto.AddSkusToDraftPoolResponse
import cc.miaooo.waves.purchase.dto.ConfirmPurchaseDraftRequest
import cc.miaooo.waves.purchase.dto.ConfirmPurchaseDraftResponse
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrderRequest
import cc.miaooo.waves.purchase.dto.DraftPoolTouchedEntry
import cc.miaooo.waves.purchase.dto.PurchaseDraftConfirmPreviewItemDto
import cc.miaooo.waves.purchase.dto.PurchaseDraftConfirmPreviewResponse
import cc.miaooo.waves.purchase.dto.PurchaseDraftPoolItemResponse
import cc.miaooo.waves.purchase.dto.PurchaseDraftPoolResponse
import cc.miaooo.waves.purchase.dto.PurchaseDraftPoolSourceResponse
import cc.miaooo.waves.purchase.dto.PurchaseDraftPoolStatsResponse
import cc.miaooo.waves.purchase.dto.PurchaseOrderItemRequest
import cc.miaooo.waves.purchase.dto.WarehouseStockSnapshotDto
import cc.miaooo.waves.purchase.entity.PurchaseDraftPool
import cc.miaooo.waves.purchase.entity.PurchaseDraftPoolItem
import cc.miaooo.waves.purchase.entity.PurchaseDraftPoolSource
import cc.miaooo.waves.purchase.entity.PurchaseDraftPoolStatus
import cc.miaooo.waves.purchase.entity.PurchaseDraftSourceStatus
import cc.miaooo.waves.purchase.repository.PurchaseDraftPoolRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 采购草稿池（临时合单池）核心服务：
 * - 入池时机后置：由人工或后续包裹分仓分物流缺货确认后调用 [addSkusToPool]，按 `(supplierCode, currencyCode)` 自动并入 `OPEN` 临时单并重算阶梯价；
 * - 监听销售订单取消事件，自动扣减对应 `OPEN` 临时单需求量，归零时自动关闭；
 * - 确认转正式采购单前实时拉取每个仓库的可用库存，全仓可用库存 > 配置阈值（默认 10，`WAVES_PURCHASE_STOCK_WARN_THRESHOLD`）时强制要求二次确认。
 */
@Service
@Transactional
class PurchaseDraftPoolService(
    private val draftPoolRepository: PurchaseDraftPoolRepository,
    private val skuSupplierService: SkuSupplierService,
    private val supplierService: SupplierService,
    private val purchaseOrderService: PurchaseOrderService,
    private val inventoryFeignClient: InventoryFeignClient,
    private val properties: PurchaseDraftPoolProperties,
) {

    private val log = LoggerFactory.getLogger(javaClass)
    private val poolLock = Any()

    /**
     * 人工 / 后续包裹分仓缺货确认后，将 SKU 加入采购草稿池（按同供应商+同币种自动合单）。
     * 若携带 `sourceOrderCode`，按 `(SALES_ORDER, sourceOrderCode, skuCode)` 唯一防重。
     */
    fun addSkusToPool(request: AddSkusToDraftPoolRequest): AddSkusToDraftPoolResponse = synchronized(poolLock) {
        val mergedInputs = LinkedHashMap<Pair<String, String?>, Int>()
        for (item in request.items) {
            val sku = item.skuCode.trim()
            if (sku.isEmpty()) continue
            val sup = item.supplierCode?.trim()?.takeIf { it.isNotEmpty() }
            val key = sku to sup
            mergedInputs[key] = (mergedInputs[key] ?: 0) + item.quantity.coerceAtLeast(1)
        }
        if (mergedInputs.isEmpty()) {
            throw BusinessException(BusinessException.PURCHASE_DRAFT_INVALID, "待入池 SKU 列表不能为空")
        }
        val orderCode = request.sourceOrderCode?.trim()?.takeIf { it.isNotEmpty() }
        val sourceType = if (orderCode != null) SOURCE_SALES_ORDER else SOURCE_MANUAL
        val sourceCode = orderCode ?: "MANUAL-${LocalDateTime.now().format(CODE_TS_FORMAT)}-${randomHex4()}"

        return mergeEntries(
            sourceType = sourceType,
            sourceCode = sourceCode,
            enforceDedupe = orderCode != null,
            entries = mergedInputs.entries.map { Triple(it.key.first, it.value, it.key.second) },
        )
    }

    /**
     * 消费 `SalesOrderCancelled` 事件：扣减 `OPEN` 临时单中对应订单需求，归零时自动置为 `DISCARDED`。
     * 已转正（`CONVERTED`）的采购单不自动回退。
     */
    fun handleSalesOrderCancelled(salesOrderCode: String) = synchronized(poolLock) {
        val orderCode = salesOrderCode.trim()
        if (orderCode.isEmpty()) return
        val pools = draftPoolRepository.findOpenBySource(SOURCE_SALES_ORDER, orderCode)
        for (pool in pools) {
            var changed = false
            for (src in pool.sources) {
                if (src.sourceType == SOURCE_SALES_ORDER &&
                    src.sourceCode == orderCode &&
                    src.status == PurchaseDraftSourceStatus.ACTIVE
                ) {
                    src.status = PurchaseDraftSourceStatus.CANCELLED
                    changed = true
                    val item = pool.items.firstOrNull { it.skuCode == src.skuCode }
                    if (item != null) {
                        item.demandQuantity = (item.demandQuantity - src.quantity).coerceAtLeast(0)
                        item.plannedQuantity = (item.plannedQuantity - src.quantity).coerceAtLeast(0)
                        if (item.demandQuantity <= 0 && item.plannedQuantity <= 0) {
                            pool.items.remove(item)
                        } else {
                            val binding = skuSupplierService.resolveBinding(item.skuCode, pool.supplierCode)
                            if (binding != null) {
                                val (unitPrice, _) = skuSupplierService.resolveUnitPrice(binding, item.plannedQuantity.coerceAtLeast(1))
                                item.unitPrice = unitPrice
                            }
                        }
                    }
                }
            }
            if (!changed) continue
            if (pool.items.isEmpty()) {
                pool.status = PurchaseDraftPoolStatus.DISCARDED
                pool.remark = appendRemark(pool.remark, "来源销售订单全部取消，自动关闭（$orderCode）")
            }
            draftPoolRepository.save(pool)
        }
    }

    fun updateItemQuantity(draftCode: String, skuCode: String, plannedQuantity: Int): PurchaseDraftPoolResponse =
        synchronized(poolLock) {
            if (plannedQuantity < 1) {
                throw BusinessException(BusinessException.PURCHASE_DRAFT_INVALID, "拟采购数量必须大于等于 1")
            }
            val pool = requireOpenPool(draftCode)
            val normSku = skuCode.trim()
            val item = pool.items.firstOrNull { it.skuCode == normSku }
                ?: throw BusinessException(BusinessException.PURCHASE_DRAFT_INVALID, "草稿池中不存在 SKU: $normSku")
            item.plannedQuantity = plannedQuantity
            val binding = skuSupplierService.resolveBinding(normSku, pool.supplierCode)
            if (binding != null) {
                val (unitPrice, _) = skuSupplierService.resolveUnitPrice(binding, plannedQuantity)
                item.unitPrice = unitPrice
                item.minOrderQuantity = binding.minOrderQuantity
                item.sourceUrl = binding.sourceUrl
            }
            toResponse(draftPoolRepository.save(pool))
        }

    fun removeItem(draftCode: String, skuCode: String): PurchaseDraftPoolResponse = synchronized(poolLock) {
        val pool = requireOpenPool(draftCode)
        val normSku = skuCode.trim()
        val removed = pool.items.removeIf { it.skuCode == normSku }
        if (!removed) {
            throw BusinessException(BusinessException.PURCHASE_DRAFT_INVALID, "草稿池中不存在 SKU: $normSku")
        }
        if (pool.items.isEmpty()) {
            pool.status = PurchaseDraftPoolStatus.DISCARDED
            pool.remark = appendRemark(pool.remark, "明细已全部移除，自动关闭")
        }
        toResponse(draftPoolRepository.save(pool))
    }

    fun discard(draftCode: String, remark: String = ""): PurchaseDraftPoolResponse = synchronized(poolLock) {
        val pool = requireOpenPool(draftCode)
        pool.status = PurchaseDraftPoolStatus.DISCARDED
        if (remark.isNotBlank()) {
            pool.remark = appendRemark(pool.remark, remark.trim())
        }
        toResponse(draftPoolRepository.save(pool))
    }

    @Transactional(readOnly = true)
    fun getByDraftCode(draftCode: String): PurchaseDraftPoolResponse {
        val pool = draftPoolRepository.findByDraftCode(draftCode)
            ?: throw BusinessException(BusinessException.PURCHASE_DRAFT_NOT_FOUND, "采购草稿池临时单不存在: $draftCode")
        return toResponse(pool)
    }

    @Transactional(readOnly = true)
    fun search(
        status: PurchaseDraftPoolStatus?,
        supplierCode: String?,
        keyword: String?,
        pageable: Pageable,
    ): PageResponse<PurchaseDraftPoolResponse> =
        draftPoolRepository.search(status, supplierCode, keyword, pageable).toResponse { toResponse(it) }

    @Transactional(readOnly = true)
    fun stats(): PurchaseDraftPoolStatsResponse {
        val byStatus = PurchaseDraftPoolStatus.entries.associate {
            it.name to draftPoolRepository.countByStatus(it)
        }
        return PurchaseDraftPoolStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
            stockWarnThreshold = properties.stockWarnThreshold,
        )
    }

    /**
     * 确认转正前预览：实时查询全部仓库当前可用库存与在途库存，并对高于阈值的 SKU 标记告警。
     */
    @Transactional(readOnly = true)
    fun confirmPreview(draftCode: String, respectMoq: Boolean = true): PurchaseDraftConfirmPreviewResponse {
        val pool = requireOpenPool(draftCode)
        val warehouses = loadAllWarehouses()
        val threshold = properties.stockWarnThreshold
        val previewItems = mutableListOf<PurchaseDraftConfirmPreviewItemDto>()
        val highStockSkus = mutableListOf<String>()
        var estimatedTotal = BigDecimal.ZERO

        for (item in pool.items) {
            val binding = skuSupplierService.resolveBinding(item.skuCode, pool.supplierCode)
            val moq = binding?.minOrderQuantity ?: item.minOrderQuantity
            val baseQty = item.plannedQuantity.coerceAtLeast(1)
            val effectiveQty = if (respectMoq) maxOf(baseQty, moq) else baseQty
            val (unitPrice, matchedTier) = if (binding != null) {
                skuSupplierService.resolveUnitPrice(binding, effectiveQty)
            } else {
                item.unitPrice to null
            }
            val lineTotal = unitPrice.multiply(BigDecimal(effectiveQty))
            estimatedTotal = estimatedTotal.add(lineTotal)

            val stockSnapshots = buildWarehouseSnapshots(item.skuCode, warehouses)
            val totalAvail = stockSnapshots.sumOf { it.availableQty }
            val totalInTransit = stockSnapshots.sumOf { it.inTransitQty }
            val highWarn = totalAvail > threshold
            if (highWarn) highStockSkus.add(item.skuCode)

            previewItems.add(
                PurchaseDraftConfirmPreviewItemDto(
                    skuCode = item.skuCode,
                    demandQuantity = item.demandQuantity,
                    plannedQuantity = baseQty,
                    effectiveQuantity = effectiveQty,
                    minOrderQuantity = moq,
                    belowMoq = baseQty < moq,
                    unitPrice = unitPrice,
                    matchedTier = matchedTier,
                    lineTotal = lineTotal,
                    sourceUrl = binding?.sourceUrl ?: item.sourceUrl,
                    totalAvailableQty = totalAvail,
                    totalInTransitQty = totalInTransit,
                    highStockWarning = highWarn,
                    warehouses = stockSnapshots,
                ),
            )
        }

        val supplierName = supplierService.findByCode(pool.supplierCode)?.name ?: pool.supplierCode
        return PurchaseDraftConfirmPreviewResponse(
            draftCode = pool.draftCode,
            supplierCode = pool.supplierCode,
            supplierName = supplierName,
            currencyCode = pool.currencyCode,
            status = pool.status,
            respectMoq = respectMoq,
            stockWarnThreshold = threshold,
            hasHighStockWarning = highStockSkus.isNotEmpty(),
            highStockSkuCodes = highStockSkus,
            estimatedTotalAmount = estimatedTotal,
            items = previewItems,
        )
    }

    /**
     * 确认将临时单转为正式采购单：
     * - 后端强制复核最终采购 SKU 的实时全仓可用库存；
     * - 任一 SKU 全仓可用库存 > `stockWarnThreshold` 且未传 `confirmHighStock = true` 时抛出 `4026`；
     * - 校验通过后创建正式 `DRAFT` 采购单（`PO-POOL-*`）并标记草稿池单为 `CONVERTED`。
     */
    fun confirmToPurchaseOrder(
        draftCode: String,
        request: ConfirmPurchaseDraftRequest,
    ): ConfirmPurchaseDraftResponse = synchronized(poolLock) {
        val pool = requireOpenPool(draftCode)

        val finalLines: List<Pair<String, Int>> = if (request.items.isNotEmpty()) {
            val merged = LinkedHashMap<String, Int>()
            for (it in request.items) {
                val sku = it.skuCode.trim()
                if (sku.isEmpty()) continue
                if (it.quantity < 1) {
                    throw BusinessException(BusinessException.PURCHASE_DRAFT_INVALID, "采购数量必须大于等于 1: $sku")
                }
                merged[sku] = (merged[sku] ?: 0) + it.quantity
            }
            merged.entries.map { it.key to it.value }
        } else {
            pool.items.map { it.skuCode to it.plannedQuantity.coerceAtLeast(1) }
        }

        if (finalLines.isEmpty()) {
            throw BusinessException(BusinessException.PURCHASE_DRAFT_INVALID, "至少需要保留一个采购 SKU")
        }

        val warehouses = loadAllWarehouses()
        val threshold = properties.stockWarnThreshold
        val highStockDetails = mutableListOf<String>()
        for ((skuCode, _) in finalLines) {
            val snapshots = buildWarehouseSnapshots(skuCode, warehouses)
            val totalAvail = snapshots.sumOf { it.availableQty }
            if (totalAvail > threshold) {
                highStockDetails.add("$skuCode(可用=$totalAvail)")
            }
        }
        if (highStockDetails.isNotEmpty() && !request.confirmHighStock) {
            throw BusinessException(
                BusinessException.PURCHASE_DRAFT_HIGH_STOCK_CONFIRM_REQUIRED,
                "以下 SKU 当前全仓可用库存超过阈值 $threshold，请二次确认后再创建采购单: ${highStockDetails.joinToString("、")}",
            )
        }

        val existingBySku = pool.items.associateBy { it.skuCode }
        val poItems = mutableListOf<PurchaseOrderItemRequest>()
        val updatedDraftItems = mutableListOf<PurchaseDraftPoolItem>()

        for ((skuCode, rawQty) in finalLines) {
            val binding = skuSupplierService.resolveBinding(skuCode, pool.supplierCode)
            val moq = binding?.minOrderQuantity ?: existingBySku[skuCode]?.minOrderQuantity ?: 1
            val effectiveQty = if (request.respectMoq) maxOf(rawQty, moq) else rawQty
            val (unitPrice, _) = if (binding != null) {
                skuSupplierService.resolveUnitPrice(binding, effectiveQty)
            } else {
                (existingBySku[skuCode]?.unitPrice ?: BigDecimal.ZERO) to null
            }
            poItems.add(
                PurchaseOrderItemRequest(
                    skuCode = skuCode,
                    quantity = effectiveQty,
                    unitPrice = unitPrice,
                ),
            )
            val itemEntity = existingBySku[skuCode] ?: PurchaseDraftPoolItem(skuCode = skuCode)
            itemEntity.plannedQuantity = effectiveQty
            itemEntity.unitPrice = unitPrice
            itemEntity.minOrderQuantity = moq
            itemEntity.sourceUrl = binding?.sourceUrl ?: itemEntity.sourceUrl
            updatedDraftItems.add(itemEntity)
        }

        val poCode = "PO-POOL-${LocalDateTime.now().format(CODE_TS_FORMAT)}-${randomHex4()}"
        val createdPo = purchaseOrderService.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = poCode,
                supplierCode = pool.supplierCode,
                items = poItems,
                currencyCode = pool.currencyCode,
            ),
        )

        pool.items.clear()
        pool.items.addAll(updatedDraftItems)
        pool.status = PurchaseDraftPoolStatus.CONVERTED
        pool.convertedPurchaseOrderCode = createdPo.purchaseOrderCode
        pool.convertedAt = LocalDateTime.now()
        val savedPool = draftPoolRepository.save(pool)

        ConfirmPurchaseDraftResponse(
            draft = toResponse(savedPool),
            purchaseOrder = createdPo,
        )
    }

    private fun mergeEntries(
        sourceType: String,
        sourceCode: String,
        enforceDedupe: Boolean,
        entries: List<Triple<String, Int, String?>>,
    ): AddSkusToDraftPoolResponse {
        val skipped = linkedSetOf<String>()
        val duplicateSkipped = linkedSetOf<String>()
        val touchedMap = LinkedHashMap<String, Pair<PurchaseDraftPool, Pair<String, MutableSet<String>>>>()

        for ((skuCode, qty, requestedSup) in entries) {
            if (enforceDedupe && draftPoolRepository.existsSource(sourceType, sourceCode, skuCode)) {
                duplicateSkipped.add(skuCode)
                continue
            }
            val binding = skuSupplierService.resolveBinding(skuCode, requestedSup)
            if (binding == null) {
                skipped.add(skuCode)
                continue
            }
            val currency = binding.currencyCode.trim().uppercase().ifEmpty { "CNY" }
            val key = "${binding.supplierCode}|$currency"
            val pair = touchedMap.getOrPut(key) {
                val existing = draftPoolRepository.findOpenBySupplierAndCurrency(binding.supplierCode, currency)
                if (existing != null) {
                    existing to ("MERGED" to linkedSetOf())
                } else {
                    val created = PurchaseDraftPool().apply {
                        draftCode = "PDP-${LocalDateTime.now().format(CODE_TS_FORMAT)}-${randomHex4()}"
                        supplierCode = binding.supplierCode
                        currencyCode = currency
                        status = PurchaseDraftPoolStatus.OPEN
                    }
                    created to ("CREATED" to linkedSetOf())
                }
            }
            val pool = pair.first
            val item = pool.items.firstOrNull { it.skuCode == skuCode }
            if (item != null) {
                item.demandQuantity += qty
                item.plannedQuantity += qty
                item.minOrderQuantity = binding.minOrderQuantity
                if (binding.sourceUrl.isNotBlank()) item.sourceUrl = binding.sourceUrl
                val (unitPrice, _) = skuSupplierService.resolveUnitPrice(binding, item.plannedQuantity)
                item.unitPrice = unitPrice
            } else {
                val (unitPrice, _) = skuSupplierService.resolveUnitPrice(binding, qty)
                pool.items.add(
                    PurchaseDraftPoolItem(
                        skuCode = skuCode,
                        demandQuantity = qty,
                        plannedQuantity = qty,
                        unitPrice = unitPrice,
                        minOrderQuantity = binding.minOrderQuantity,
                        sourceUrl = binding.sourceUrl,
                    ),
                )
            }
            pool.sources.add(
                PurchaseDraftPoolSource(
                    sourceType = sourceType,
                    sourceCode = sourceCode,
                    skuCode = skuCode,
                    quantity = qty,
                    status = PurchaseDraftSourceStatus.ACTIVE,
                ),
            )
            pair.second.second.add(skuCode)
        }

        val touchedResponses = touchedMap.values.map { (pool, meta) ->
            val saved = draftPoolRepository.save(pool)
            DraftPoolTouchedEntry(
                draftCode = saved.draftCode,
                supplierCode = saved.supplierCode,
                supplierName = supplierService.findByCode(saved.supplierCode)?.name ?: saved.supplierCode,
                currencyCode = saved.currencyCode,
                action = meta.first,
                affectedSkuCodes = meta.second.toList(),
            )
        }

        return AddSkusToDraftPoolResponse(
            drafts = touchedResponses,
            skippedSkuCodes = skipped.toList(),
            duplicateSkippedSkuCodes = duplicateSkipped.toList(),
        )
    }

    private fun requireOpenPool(draftCode: String): PurchaseDraftPool {
        val pool = draftPoolRepository.findByDraftCode(draftCode)
            ?: throw BusinessException(BusinessException.PURCHASE_DRAFT_NOT_FOUND, "采购草稿池临时单不存在: $draftCode")
        if (pool.status != PurchaseDraftPoolStatus.OPEN) {
            throw BusinessException(
                BusinessException.PURCHASE_DRAFT_STATUS_INVALID,
                "仅 OPEN 状态的草稿池临时单允许此操作，当前状态: ${pool.status}",
            )
        }
        return pool
    }

    private fun loadAllWarehouses(): List<WarehouseClientResponse> =
        runCatching { inventoryFeignClient.listWarehouses(0, 200).unwrapOrThrow().content }
            .onFailure { log.warn("查询仓库列表失败，将仅显示库存记录中存在的仓库: {}", it.message) }
            .getOrDefault(emptyList())

    private fun buildWarehouseSnapshots(
        skuCode: String,
        warehouses: List<WarehouseClientResponse>,
    ): List<WarehouseStockSnapshotDto> {
        val invList: List<InventoryClientResponse> =
            inventoryFeignClient.listBySku(skuCode).unwrapOrThrow()
        val invByWarehouse = invList.associateBy { it.warehouseCode }
        val whNameByCode = warehouses.associate { it.code to it.name }
        val allCodes = linkedSetOf<String>()
        warehouses.forEach { if (it.code.isNotBlank()) allCodes.add(it.code) }
        invList.forEach { if (it.warehouseCode.isNotBlank()) allCodes.add(it.warehouseCode) }

        return allCodes.map { whCode ->
            val inv = invByWarehouse[whCode]
            WarehouseStockSnapshotDto(
                warehouseCode = whCode,
                warehouseName = whNameByCode[whCode]?.takeIf { it.isNotBlank() } ?: whCode,
                availableQty = inv?.availableQty ?: 0,
                lockedQty = inv?.lockedQty ?: 0,
                inTransitQty = inv?.inTransitQty ?: 0,
                totalQty = inv?.totalQty ?: 0,
            )
        }.sortedWith(compareByDescending<WarehouseStockSnapshotDto> { it.availableQty }.thenBy { it.warehouseCode })
    }

    private fun toResponse(pool: PurchaseDraftPool): PurchaseDraftPoolResponse {
        val supplierName = supplierService.findByCode(pool.supplierCode)?.name ?: pool.supplierCode
        val itemDtos = pool.items.map {
            PurchaseDraftPoolItemResponse(
                skuCode = it.skuCode,
                demandQuantity = it.demandQuantity,
                plannedQuantity = it.plannedQuantity,
                unitPrice = it.unitPrice,
                minOrderQuantity = it.minOrderQuantity,
                sourceUrl = it.sourceUrl,
                lineTotal = it.unitPrice.multiply(BigDecimal(it.plannedQuantity)),
            )
        }
        val sourceDtos = pool.sources
            .sortedByDescending { it.createdAt }
            .map {
                PurchaseDraftPoolSourceResponse(
                    sourceType = it.sourceType,
                    sourceCode = it.sourceCode,
                    skuCode = it.skuCode,
                    quantity = it.quantity,
                    status = it.status,
                    createdAt = it.createdAt,
                )
            }
        return PurchaseDraftPoolResponse(
            id = pool.id,
            draftCode = pool.draftCode,
            supplierCode = pool.supplierCode,
            supplierName = supplierName,
            currencyCode = pool.currencyCode,
            status = pool.status,
            convertedPurchaseOrderCode = pool.convertedPurchaseOrderCode,
            convertedAt = pool.convertedAt,
            remark = pool.remark,
            totalPlannedQuantity = itemDtos.sumOf { it.plannedQuantity },
            estimatedTotalAmount = itemDtos.fold(BigDecimal.ZERO) { acc, i -> acc.add(i.lineTotal) },
            items = itemDtos,
            sources = sourceDtos,
            createdAt = pool.createdAt,
            updatedAt = pool.updatedAt,
        )
    }

    private fun appendRemark(existing: String, addition: String): String =
        if (existing.isBlank()) addition else "$existing; $addition"

    private fun randomHex4(): String =
        UUID.randomUUID().toString().replace("-", "").take(4).uppercase()

    companion object {
        const val SOURCE_SALES_ORDER = "SALES_ORDER"
        const val SOURCE_MANUAL = "MANUAL"
        private val CODE_TS_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
    }
}
