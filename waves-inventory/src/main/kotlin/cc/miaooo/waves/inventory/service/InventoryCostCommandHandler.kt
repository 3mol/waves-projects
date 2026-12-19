package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.common.event.InventoryCostChanged
import cc.miaooo.waves.common.event.InventoryCostChangedPayload
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.inventory.entity.CostVarianceEntry
import cc.miaooo.waves.inventory.entity.InventoryCostLedger
import cc.miaooo.waves.inventory.entity.InventoryCostPriceSnapshot
import cc.miaooo.waves.inventory.entity.InventoryCostSnapshot
import cc.miaooo.waves.inventory.entity.TransferInTransitCost
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import cc.miaooo.waves.inventory.repository.CostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InventoryCostPriceSnapshotRepository
import cc.miaooo.waves.inventory.repository.InventoryCostSnapshotRepository
import cc.miaooo.waves.inventory.repository.TransferInTransitCostRepository
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Write Side：强一致性存货移动加权平均（WAC）CQRS 命令处理器。
 *
 * 并发模型：按 `(warehouseCode, skuCode)` 粒度在 `AggregateLockRegistry` 内串行，
 * 并在 db profile 下辅以 `inventory_cost_snapshot` 的 `SELECT ... FOR UPDATE` 悲观行锁 + `@Version` 乐观锁。
 */
@Service
@Transactional
class InventoryCostCommandHandler @Autowired constructor(
    private val ledgerRepository: InventoryCostLedgerRepository,
    private val snapshotRepository: InventoryCostSnapshotRepository,
    private val priceSnapshotRepository: InventoryCostPriceSnapshotRepository,
    private val varianceRepository: CostVarianceEntryRepository,
    private val transitCostRepository: TransferInTransitCostRepository,
    private val auditService: InventoryCostAuditService,
    private val aggregateLockRegistry: AggregateLockRegistry,
    private val baseFinanceClient: InventoryBaseFinanceClient = NoOpInventoryBaseFinanceClient,
    private val eventPublisher: EventPublisher? = null,
    private val meterRegistry: MeterRegistry? = null,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    data class CostPostingResult(
        val ledger: InventoryCostLedger,
        val snapshot: InventoryCostSnapshot,
        val costDeltaBase: BigDecimal,
        val unitCostApplied: BigDecimal,
        val varianceAmountBase: BigDecimal,
        val idempotentHit: Boolean = false,
    )

    /**
     * 入库成本过账（采购入库 / 销退入库 / 调拨入库 / 手工入库）。
     * - 未传成本且为 `PURCHASE_INBOUND`: 回退 0 并记 `MISSING_COST_BASIS` 差异告警。
     * - 未传成本且为 `RETURN_INBOUND` / `STOCK_ADJUST_IN` / `TRANSFER_IN`: 优先按当前均价 `P0` 计算，若 `P0 == 0` 则回退 0 并记 `MISSING_COST_BASIS`。
     */
    fun recordInboundCost(
        warehouseCode: String,
        skuCode: String,
        quantity: Int,
        entryType: CostLedgerEntryType,
        sourceDocType: String,
        sourceDocCode: String,
        idempotencyKey: String,
        unitCostBase: BigDecimal? = null,
        totalCostBase: BigDecimal? = null,
        currencyCode: String? = null,
        exchangeRate: BigDecimal? = null,
        reasonCode: String = entryType.name,
        reasonDetail: String = "入库自动成本过账: $sourceDocCode",
        occurredAt: LocalDateTime = LocalDateTime.now(),
    ): CostPostingResult = withCostLock(warehouseCode, skuCode) {
        val normalizedKey = normalizeIdempotencyKey(idempotencyKey)
        existingPosting(normalizedKey, warehouseCode, skuCode)?.let { return@withCostLock it }

        val snapshot = getOrCreateSnapshot(warehouseCode, skuCode)
        val before = snapshot.toAuditState()
        val state = snapshot.toCostState()

        val resolvedTotalCost = when {
            totalCostBase != null -> InventoryWacCalculator.roundAmount(totalCostBase)
            unitCostBase != null -> InventoryWacCalculator.roundAmount(
                unitCostBase.multiply(BigDecimal.valueOf(quantity.toLong())),
            )
            entryType == CostLedgerEntryType.PURCHASE_INBOUND -> InventoryWacCalculator.ZERO_AMOUNT
            else -> InventoryWacCalculator.roundAmount(
                state.unitCost.multiply(BigDecimal.valueOf(quantity.toLong())),
            )
        }
        val missingCost = totalCostBase == null && unitCostBase == null &&
            (entryType == CostLedgerEntryType.PURCHASE_INBOUND || state.unitCost.signum() == 0)

        val wac = InventoryWacCalculator.applyInbound(state, quantity, resolvedTotalCost)
        val posting = persistPosting(
            snapshot = snapshot,
            before = before,
            entryType = entryType,
            sourceDocType = sourceDocType,
            sourceDocCode = sourceDocCode,
            idempotencyKey = normalizedKey,
            qtyDelta = quantity,
            wac = wac,
            currencyCode = InventoryBaseFinanceClient.normalizeCurrency(currencyCode),
            exchangeRate = exchangeRate ?: InventoryBaseFinanceClient.IDENTITY_RATE,
            originalAmount = resolvedTotalCost,
            reasonCode = reasonCode,
            reasonDetail = reasonDetail,
            occurredAt = occurredAt,
        )
        if (missingCost) {
            recordVariance(
                warehouseCode = warehouseCode,
                skuCode = skuCode,
                periodKey = posting.ledger.periodKey,
                varianceType = CostVarianceType.MISSING_COST_BASIS,
                amountBase = InventoryWacCalculator.ZERO_AMOUNT,
                sourceDocType = sourceDocType,
                sourceDocCode = sourceDocCode,
                ledgerId = posting.ledger.id,
                remark = "入库未提供成本依据，已暂按 0 或当前均价过账",
            )
        }
        posting
    }

    /**
     * 出库成本过账（销售出库 / 调拨出库 / 手工出库）。
     */
    fun recordOutboundCost(
        warehouseCode: String,
        skuCode: String,
        quantity: Int,
        entryType: CostLedgerEntryType,
        sourceDocType: String,
        sourceDocCode: String,
        idempotencyKey: String,
        reasonCode: String = entryType.name,
        reasonDetail: String = "出库自动成本结转: $sourceDocCode",
        occurredAt: LocalDateTime = LocalDateTime.now(),
    ): CostPostingResult = withCostLock(warehouseCode, skuCode) {
        val normalizedKey = normalizeIdempotencyKey(idempotencyKey)
        existingPosting(normalizedKey, warehouseCode, skuCode)?.let { return@withCostLock it }

        val snapshot = getOrCreateSnapshot(warehouseCode, skuCode)
        val before = snapshot.toAuditState()
        val wac = InventoryWacCalculator.applyOutbound(snapshot.toCostState(), quantity)

        persistPosting(
            snapshot = snapshot,
            before = before,
            entryType = entryType,
            sourceDocType = sourceDocType,
            sourceDocCode = sourceDocCode,
            idempotencyKey = normalizedKey,
            qtyDelta = -quantity,
            wac = wac,
            currencyCode = baseFinanceClient.baseCurrency,
            exchangeRate = InventoryBaseFinanceClient.IDENTITY_RATE,
            originalAmount = wac.costDeltaBase,
            reasonCode = reasonCode,
            reasonDetail = reasonDetail,
            occurredAt = occurredAt,
        )
    }

    /**
     * 采购退货出库成本过账（带退货价差与防负触底保护）。
     */
    fun recordPurchaseReturnCost(
        warehouseCode: String,
        skuCode: String,
        quantity: Int,
        sourceDocType: String,
        sourceDocCode: String,
        idempotencyKey: String,
        unitCostBase: BigDecimal? = null,
        totalCostBase: BigDecimal? = null,
        currencyCode: String? = null,
        exchangeRate: BigDecimal? = null,
        occurredAt: LocalDateTime = LocalDateTime.now(),
    ): CostPostingResult = withCostLock(warehouseCode, skuCode) {
        val normalizedKey = normalizeIdempotencyKey(idempotencyKey)
        existingPosting(normalizedKey, warehouseCode, skuCode)?.let { return@withCostLock it }

        val snapshot = getOrCreateSnapshot(warehouseCode, skuCode)
        val before = snapshot.toAuditState()
        val state = snapshot.toCostState()
        val returnCost = when {
            totalCostBase != null -> InventoryWacCalculator.roundAmount(totalCostBase)
            unitCostBase != null -> InventoryWacCalculator.roundAmount(
                unitCostBase.multiply(BigDecimal.valueOf(quantity.toLong())),
            )
            else -> InventoryWacCalculator.roundAmount(
                state.unitCost.multiply(BigDecimal.valueOf(quantity.toLong())),
            )
        }
        val wac = InventoryWacCalculator.applyPurchaseReturn(state, quantity, returnCost)
        val posting = persistPosting(
            snapshot = snapshot,
            before = before,
            entryType = CostLedgerEntryType.PURCHASE_RETURN_OUT,
            sourceDocType = sourceDocType,
            sourceDocCode = sourceDocCode,
            idempotencyKey = normalizedKey,
            qtyDelta = -quantity,
            wac = wac,
            currencyCode = InventoryBaseFinanceClient.normalizeCurrency(currencyCode),
            exchangeRate = exchangeRate ?: InventoryBaseFinanceClient.IDENTITY_RATE,
            originalAmount = returnCost.negate(),
            reasonCode = CostLedgerEntryType.PURCHASE_RETURN_OUT.name,
            reasonDetail = "采购退货出库成本冲减: $sourceDocCode",
            occurredAt = occurredAt,
        )
        if (wac.varianceAmountBase.signum() != 0) {
            recordVariance(
                warehouseCode = warehouseCode,
                skuCode = skuCode,
                periodKey = posting.ledger.periodKey,
                varianceType = CostVarianceType.PURCHASE_RETURN_VARIANCE,
                amountBase = wac.varianceAmountBase,
                sourceDocType = sourceDocType,
                sourceDocCode = sourceDocCode,
                ledgerId = posting.ledger.id,
                remark = "采购退货成本与当前存货结存不一致差额",
            )
        }
        posting
    }

    /**
     * 调拨出库（源仓）结转成本并挂接调拨在途台账。
     * 多张 `TransferOrder` 可共享同一 `MultiPackageShipment` (`shipmentCode`)，
     * 因此对同一 `(shipmentCode, skuCode)` 重复调用时累加 `quantity` 与 `goodsCostBase`。
     */
    fun recordTransferOutCost(
        fromWarehouseCode: String,
        toWarehouseCode: String,
        transferOrderCode: String,
        shipmentCode: String,
        outboundOrderCode: String,
        skuCode: String,
        quantity: Int,
        idempotencyKey: String,
        occurredAt: LocalDateTime = LocalDateTime.now(),
    ): CostPostingResult {
        val posting = recordOutboundCost(
            warehouseCode = fromWarehouseCode,
            skuCode = skuCode,
            quantity = quantity,
            entryType = CostLedgerEntryType.TRANSFER_OUT,
            sourceDocType = "OUTBOUND_ORDER",
            sourceDocCode = outboundOrderCode,
            idempotencyKey = idempotencyKey,
            reasonCode = "TRANSFER_OUT",
            reasonDetail = "调拨出库挂账在途: shipment=$shipmentCode, to=$toWarehouseCode",
            occurredAt = occurredAt,
        )
        if (!posting.idempotentHit) {
            val goodsCostOut = InventoryWacCalculator.roundAmount(posting.costDeltaBase.abs())
            val existing = transitCostRepository.findByShipmentCodeAndSkuCode(shipmentCode, skuCode)
            if (existing != null && existing.status == TransferTransitCostStatus.IN_TRANSIT) {
                existing.quantity += quantity
                existing.goodsCostBase = InventoryWacCalculator.roundAmount(existing.goodsCostBase.add(goodsCostOut))
                existing.outboundOrderCode = outboundOrderCode
                transitCostRepository.save(existing)
            } else if (existing == null) {
                transitCostRepository.save(
                    TransferInTransitCost().apply {
                        this.shipmentCode = shipmentCode
                        this.transferOrderCode = transferOrderCode
                        this.fromWarehouseCode = fromWarehouseCode
                        this.toWarehouseCode = toWarehouseCode
                        this.skuCode = skuCode
                        this.quantity = quantity
                        this.goodsCostBase = goodsCostOut
                        this.status = TransferTransitCostStatus.IN_TRANSIT
                        this.outboundOrderCode = outboundOrderCode
                    },
                )
            } else {
                log.warn(
                    "调拨在途成本已核销但收到追加出库: shipment={}, sku={}, outbound={}",
                    shipmentCode, skuCode, outboundOrderCode,
                )
            }
        }
        return posting
    }

    /**
     * 调拨签收（目的仓）：释放在途货物成本 + 头程运费按货值（缺省按数量）零尾差资本化入目的仓。
     * - `fromShipmentEvent == true` 且找不到对应在途记录时抛 `COST_TRANSIT_RECORD_MISSING (5051)` 供 Kafka 重试/DLT 自愈。
     * - 手工/直接 `TRANSFER` 入库确认（`fromShipmentEvent == false`）且无在途记录时，平滑回退为入库均价/0 + `MISSING_COST_BASIS` 差异。
     */
    fun capitalizeTransferShipment(
        inboundOrderCode: String,
        destinationWarehouseCode: String,
        shipmentCode: String,
        items: List<Pair<String, Int>>,
        freight: BigDecimal? = null,
        freightCurrency: String = "CNY",
        freightExchangeRate: BigDecimal? = null,
        fromShipmentEvent: Boolean = false,
        occurredAt: LocalDateTime = LocalDateTime.now(),
    ) {
        if (items.isEmpty()) return

        val transitRecords = linkedMapOf<String, TransferInTransitCost>()
        val missingSkus = mutableListOf<String>()
        items.forEach { (skuCode, _) ->
            val rec = transitCostRepository.findByShipmentCodeAndSkuCode(shipmentCode, skuCode)
            if (rec != null) {
                transitRecords[skuCode] = rec
            } else {
                missingSkus.add(skuCode)
            }
        }

        if (fromShipmentEvent && missingSkus.isNotEmpty()) {
            throw BusinessException(
                BusinessException.COST_TRANSIT_RECORD_MISSING,
                "调拨在途成本记录尚未到达: shipment=$shipmentCode, missingSkus=${missingSkus.joinToString(",")}",
            )
        }

        val normalizedFreightCurrency = InventoryBaseFinanceClient.normalizeCurrency(freightCurrency)
        val resolvedFreightRate = if (freight != null && freight.signum() > 0) {
            freightExchangeRate?.takeIf { it.signum() > 0 }
                ?.setScale(InventoryBaseFinanceClient.RATE_SCALE, RoundingMode.HALF_UP)
                ?: baseFinanceClient.resolveRate(normalizedFreightCurrency, baseFinanceClient.baseCurrency, occurredAt.toLocalDate())
        } else {
            InventoryBaseFinanceClient.IDENTITY_RATE
        }
        val freightBase = if (freight != null && freight.signum() > 0) {
            InventoryWacCalculator.roundAmount(freight.multiply(resolvedFreightRate))
        } else {
            InventoryWacCalculator.ZERO_AMOUNT
        }

        val allocationInputs = items.map { (skuCode, qty) ->
            val goodsCost = transitRecords[skuCode]?.goodsCostBase ?: InventoryWacCalculator.ZERO_AMOUNT
            InventoryWacCalculator.FreightAllocationItem(
                skuCode = skuCode,
                quantity = qty,
                goodsCostBase = goodsCost,
            )
        }
        val freightBySku = InventoryWacCalculator.allocateFreight(freightBase, allocationInputs)

        items.forEach { (skuCode, qty) ->
            val transit = transitRecords[skuCode]
            val allocatedFreight = freightBySku[skuCode] ?: InventoryWacCalculator.ZERO_AMOUNT
            val idempotencyKey = "IB:$inboundOrderCode:$skuCode:TRANSFER_IN"
            if (transit != null) {
                val totalInCost = InventoryWacCalculator.roundAmount(transit.goodsCostBase.add(allocatedFreight))
                recordInboundCost(
                    warehouseCode = destinationWarehouseCode,
                    skuCode = skuCode,
                    quantity = qty,
                    entryType = CostLedgerEntryType.TRANSFER_IN,
                    sourceDocType = "INBOUND_ORDER",
                    sourceDocCode = inboundOrderCode,
                    idempotencyKey = idempotencyKey,
                    totalCostBase = totalInCost,
                    currencyCode = normalizedFreightCurrency,
                    exchangeRate = resolvedFreightRate,
                    reasonCode = "TRANSFER_IN_CAPITALIZE",
                    reasonDetail = "调拨签收资本化: shipment=$shipmentCode, goods=${transit.goodsCostBase}, freight=$allocatedFreight",
                    occurredAt = occurredAt,
                )
                if (transit.status != TransferTransitCostStatus.CAPITALIZED) {
                    transit.allocatedFreightBase = allocatedFreight
                    transit.status = TransferTransitCostStatus.CAPITALIZED
                    transit.inboundOrderCode = inboundOrderCode
                    transit.capitalizedAt = occurredAt
                    transitCostRepository.save(transit)
                }
            } else {
                // 手工确认调拨入库且无对应在途成本记录时平滑降级
                recordInboundCost(
                    warehouseCode = destinationWarehouseCode,
                    skuCode = skuCode,
                    quantity = qty,
                    entryType = CostLedgerEntryType.TRANSFER_IN,
                    sourceDocType = "INBOUND_ORDER",
                    sourceDocCode = inboundOrderCode,
                    idempotencyKey = idempotencyKey,
                    totalCostBase = if (allocatedFreight.signum() > 0) allocatedFreight else null,
                    currencyCode = normalizedFreightCurrency,
                    exchangeRate = resolvedFreightRate,
                    reasonCode = "TRANSFER_IN_FALLBACK",
                    reasonDetail = "调拨入库无在途成本记录，已回退过账: shipment=$shipmentCode",
                    occurredAt = occurredAt,
                )
            }
        }
    }

    /**
     * 前置校验货件内全部 SKU 的调拨在途成本记录均已就绪（供消费端在变更物理库存前快速失败重试）。
     */
    fun verifyTransitRecordsPresent(shipmentCode: String, skuCodes: Collection<String>) {
        val missingSkus = skuCodes
            .distinct()
            .filter { transitCostRepository.findByShipmentCodeAndSkuCode(shipmentCode, it) == null }
        if (missingSkus.isNotEmpty()) {
            throw BusinessException(
                BusinessException.COST_TRANSIT_RECORD_MISSING,
                "调拨在途成本记录尚未到达: shipment=$shipmentCode, missingSkus=${missingSkus.joinToString(",")}",
            )
        }
    }

    /**
     * 从多包裹货件完成事件提取汇总 SKU 数量并触发资本化。
     */
    fun capitalizeFromShipmentPayload(
        inboundOrderCode: String,
        payload: ShipmentCompletedPayload,
        occurredAt: LocalDateTime = LocalDateTime.now(),
    ) {
        val qtyBySku = linkedMapOf<String, Int>()
        payload.boxes.forEach { box ->
            box.items.forEach { item ->
                if (item.quantity > 0) {
                    qtyBySku[item.skuCode] = (qtyBySku[item.skuCode] ?: 0) + item.quantity
                }
            }
        }
        capitalizeTransferShipment(
            inboundOrderCode = inboundOrderCode,
            destinationWarehouseCode = payload.destinationWarehouseCode,
            shipmentCode = payload.shipmentCode,
            items = qtyBySku.entries.map { it.key to it.value },
            freight = payload.freight,
            freightCurrency = payload.freightCurrency,
            freightExchangeRate = payload.freightExchangeRate,
            fromShipmentEvent = true,
            occurredAt = occurredAt,
        )
    }

    /**
     * 库存手工调整（`AVAILABLE` 桶增减）成本过账。
     */
    fun recordAdjustmentCost(
        warehouseCode: String,
        skuCode: String,
        delta: Int,
        referenceCode: String,
        referenceType: String,
        unitCostBase: BigDecimal? = null,
        reasonCode: String = if (delta > 0) "STOCK_ADJUST_IN" else "STOCK_ADJUST_OUT",
        reasonDetail: String = "库存调整: $referenceType/$referenceCode delta=$delta",
        occurredAt: LocalDateTime = LocalDateTime.now(),
    ): CostPostingResult {
        val idempotencyKey = "ADJ:$referenceType:$referenceCode:$warehouseCode:$skuCode:$delta"
        return if (delta > 0) {
            recordInboundCost(
                warehouseCode = warehouseCode,
                skuCode = skuCode,
                quantity = delta,
                entryType = CostLedgerEntryType.STOCK_ADJUST_IN,
                sourceDocType = referenceType,
                sourceDocCode = referenceCode,
                idempotencyKey = idempotencyKey,
                unitCostBase = unitCostBase,
                reasonCode = reasonCode,
                reasonDetail = reasonDetail,
                occurredAt = occurredAt,
            )
        } else {
            recordOutboundCost(
                warehouseCode = warehouseCode,
                skuCode = skuCode,
                quantity = -delta,
                entryType = CostLedgerEntryType.STOCK_ADJUST_OUT,
                sourceDocType = referenceType,
                sourceDocCode = referenceCode,
                idempotencyKey = idempotencyKey,
                reasonCode = reasonCode,
                reasonDetail = reasonDetail,
                occurredAt = occurredAt,
            )
        }
    }

    fun recordStrandedTransitMetric(transferOrderCode: String, strandedCount: Int) {
        meterRegistry?.counter(
            "waves_inventory_cost_stranded_transit_total",
            "transfer_order_code", transferOrderCode,
        )?.increment(strandedCount.toDouble())
    }

    private fun persistPosting(
        snapshot: InventoryCostSnapshot,
        before: InventoryCostAuditService.SnapshotState,
        entryType: CostLedgerEntryType,
        sourceDocType: String,
        sourceDocCode: String,
        idempotencyKey: String,
        qtyDelta: Int,
        wac: InventoryWacCalculator.WacResult,
        currencyCode: String,
        exchangeRate: BigDecimal,
        originalAmount: BigDecimal?,
        reasonCode: String,
        reasonDetail: String,
        occurredAt: LocalDateTime,
    ): CostPostingResult {
        val nextSeq = snapshot.lastLedgerSeq + 1
        val nextVersion = snapshot.snapshotVersion + 1
        val periodKey = occurredAt.format(PERIOD_FORMATTER)
        val ledgerCode = "CL-${UUID.randomUUID().toString().replace("-", "").take(16).uppercase()}"
        val operatorId = AuthContextHolder.get()?.let { it.userCode ?: it.username } ?: "SYSTEM"

        val ledger = ledgerRepository.save(
            InventoryCostLedger().apply {
                this.ledgerCode = ledgerCode
                this.warehouseCode = snapshot.warehouseCode
                this.skuCode = snapshot.skuCode
                this.ledgerSeq = nextSeq
                this.periodKey = periodKey
                this.idempotencyKey = idempotencyKey
                this.entryType = entryType
                this.sourceDocType = sourceDocType
                this.sourceDocCode = sourceDocCode
                this.qtyDelta = qtyDelta
                this.costDeltaBase = wac.costDeltaBase
                this.unitCostApplied = wac.unitCostApplied
                this.currencyCode = currencyCode
                this.exchangeRate = exchangeRate.setScale(InventoryBaseFinanceClient.RATE_SCALE, RoundingMode.HALF_UP)
                this.originalAmount = originalAmount?.let { InventoryWacCalculator.roundAmount(it) }
                this.occurredAt = occurredAt
                this.createdBy = operatorId
            },
        )

        snapshot.onHandQty = wac.qtyAfter
        snapshot.totalCostBase = wac.totalCostAfter
        snapshot.movingAvgUnitCost = wac.unitCostAfter
        snapshot.lastLedgerSeq = nextSeq
        snapshot.snapshotVersion = nextVersion
        snapshot.lastCostChangeAt = occurredAt
        snapshotRepository.save(snapshot)

        val after = snapshot.toAuditState()
        val audit = auditService.append(
            warehouseCode = snapshot.warehouseCode,
            skuCode = snapshot.skuCode,
            actionType = "COST_POSTED",
            sourceDocType = sourceDocType,
            sourceDocCode = sourceDocCode,
            before = before,
            after = after,
            deltaQty = qtyDelta,
            deltaCostBase = wac.costDeltaBase,
            varianceAmountBase = wac.varianceAmountBase,
            reasonCode = reasonCode,
            reasonDetail = reasonDetail,
            ledgerId = ledger.id,
        )

        priceSnapshotRepository.save(
            InventoryCostPriceSnapshot().apply {
                this.warehouseCode = snapshot.warehouseCode
                this.skuCode = snapshot.skuCode
                this.projectionEpoch = snapshot.projectionEpoch
                this.snapshotVersion = nextVersion
                this.ledgerSeq = nextSeq
                this.ledgerId = ledger.id ?: 0L
                this.effectiveAt = occurredAt
                this.changeType = entryType.name
                this.qtyBefore = before.onHandQty
                this.qtyAfter = after.onHandQty
                this.totalCostBefore = before.totalCostBase
                this.totalCostAfter = after.totalCostBase
                this.unitCostBefore = before.movingAvgUnitCost
                this.unitCostAfter = after.movingAvgUnitCost
                this.isActive = true
                this.auditCode = audit.auditCode
            },
        )

        meterRegistry?.counter(
            "waves_inventory_cost_command_total",
            "entry_type", entryType.name,
            "warehouse", snapshot.warehouseCode,
        )?.increment()

        publishCostChanged(snapshot, ledger)

        return CostPostingResult(
            ledger = ledger,
            snapshot = snapshot,
            costDeltaBase = wac.costDeltaBase,
            unitCostApplied = wac.unitCostApplied,
            varianceAmountBase = wac.varianceAmountBase,
        )
    }

    private fun recordVariance(
        warehouseCode: String,
        skuCode: String,
        periodKey: String,
        varianceType: CostVarianceType,
        amountBase: BigDecimal,
        sourceDocType: String,
        sourceDocCode: String,
        ledgerId: Long?,
        remark: String,
    ) {
        val scaled = InventoryWacCalculator.roundAmount(amountBase)
        varianceRepository.save(
            CostVarianceEntry().apply {
                this.varianceCode = "CV-${UUID.randomUUID().toString().replace("-", "").take(16).uppercase()}"
                this.warehouseCode = warehouseCode
                this.skuCode = skuCode
                this.periodKey = periodKey
                this.varianceType = varianceType
                this.amountBase = scaled
                this.sourceDocType = sourceDocType
                this.sourceDocCode = sourceDocCode
                this.ledgerId = ledgerId
                this.remark = remark.take(500)
            },
        )
        meterRegistry?.counter(
            "waves_inventory_cost_variance_amount_base_total",
            "variance_type", varianceType.name,
            "warehouse", warehouseCode,
        )?.increment(scaled.abs().toDouble())
    }

    private fun existingPosting(
        idempotencyKey: String,
        warehouseCode: String,
        skuCode: String,
    ): CostPostingResult? {
        val existing = ledgerRepository.findByIdempotencyKey(idempotencyKey) ?: return null
        val snapshot = getOrCreateSnapshot(warehouseCode, skuCode)
        return CostPostingResult(
            ledger = existing,
            snapshot = snapshot,
            costDeltaBase = existing.costDeltaBase,
            unitCostApplied = existing.unitCostApplied,
            varianceAmountBase = InventoryWacCalculator.ZERO_AMOUNT,
            idempotentHit = true,
        )
    }

    private fun getOrCreateSnapshot(warehouseCode: String, skuCode: String): InventoryCostSnapshot {
        snapshotRepository.findByWarehouseCodeAndSkuCodeForUpdate(warehouseCode, skuCode)?.let { return it }
        return snapshotRepository.save(
            InventoryCostSnapshot().apply {
                this.warehouseCode = warehouseCode
                this.skuCode = skuCode
                this.onHandQty = 0
                this.totalCostBase = InventoryWacCalculator.ZERO_AMOUNT
                this.movingAvgUnitCost = InventoryWacCalculator.ZERO_UNIT_COST
                this.lastLedgerSeq = 0
                this.snapshotVersion = 0
                this.projectionEpoch = 1
            },
        )
    }

    private fun <T> withCostLock(warehouseCode: String, skuCode: String, action: () -> T): T =
        aggregateLockRegistry.withCodeLock("COST:$warehouseCode:$skuCode", action)

    private fun publishCostChanged(snapshot: InventoryCostSnapshot, ledger: InventoryCostLedger) {
        val publisher = eventPublisher ?: return
        val event = InventoryCostChanged(
            aggregateId = "${snapshot.warehouseCode}:${snapshot.skuCode}",
            payload = InventoryCostChangedPayload(
                warehouseCode = snapshot.warehouseCode,
                skuCode = snapshot.skuCode,
                ledgerCode = ledger.ledgerCode,
                ledgerSeq = ledger.ledgerSeq,
                entryType = ledger.entryType,
                onHandQtyAfter = snapshot.onHandQty,
                totalCostBaseAfter = snapshot.totalCostBase,
                movingAvgUnitCostAfter = snapshot.movingAvgUnitCost,
                projectionEpoch = snapshot.projectionEpoch,
                snapshotVersion = snapshot.snapshotVersion,
                qtyDelta = ledger.qtyDelta,
                costDeltaBase = ledger.costDeltaBase,
            ),
        )
        if (publisher.isTransactional) {
            publisher.publish(event)
            return
        }
        val publish: () -> Unit = {
            runCatching { publisher.publish(event) }
                .onFailure {
                    log.warn(
                        "发布存货成本变动事件失败 wh={}, sku={}, ledger={}: {}",
                        snapshot.warehouseCode, snapshot.skuCode, ledger.ledgerCode, it.message,
                    )
                }
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    override fun afterCommit() = publish()
                },
            )
        } else {
            publish()
        }
    }

    private fun InventoryCostSnapshot.toCostState(): InventoryWacCalculator.CostState =
        InventoryWacCalculator.CostState(
            qty = onHandQty,
            totalCostBase = totalCostBase,
            unitCost = movingAvgUnitCost,
        )

    private fun InventoryCostSnapshot.toAuditState(): InventoryCostAuditService.SnapshotState =
        InventoryCostAuditService.SnapshotState(
            onHandQty = onHandQty,
            totalCostBase = totalCostBase,
            movingAvgUnitCost = movingAvgUnitCost,
            snapshotVersion = snapshotVersion,
            projectionEpoch = projectionEpoch,
        )

    private fun normalizeIdempotencyKey(raw: String): String {
        if (raw.length <= MAX_IDEMPOTENCY_KEY_LENGTH) return raw
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "SHA256:$hex"
    }

    companion object {
        private val PERIOD_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM")
        private const val MAX_IDEMPOTENCY_KEY_LENGTH = 256
    }
}
