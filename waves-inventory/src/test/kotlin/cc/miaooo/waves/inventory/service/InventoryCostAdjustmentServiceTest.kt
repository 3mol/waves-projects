package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.enum.CostSnapshotAllocationStrategy
import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.InventoryCostChanged
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.dto.BlueCostAdjustmentRequest
import cc.miaooo.waves.inventory.dto.ManualRevaluationRequest
import cc.miaooo.waves.inventory.dto.RedReversalRequest
import cc.miaooo.waves.inventory.dto.RedReverseAndRepostRequest
import cc.miaooo.waves.inventory.repository.InMemoryCostAccountingPeriodRepository
import cc.miaooo.waves.inventory.repository.InMemoryCostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostAdjustmentRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostAuditLogRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostPeriodSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostPriceSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryTransferInTransitCostRepository
import com.fasterxml.jackson.databind.ObjectMapper
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal
import java.time.LocalDateTime

class InventoryCostAdjustmentServiceTest {

    private lateinit var ledgerRepo: InMemoryInventoryCostLedgerRepository
    private lateinit var snapshotRepo: InMemoryInventoryCostSnapshotRepository
    private lateinit var priceSnapshotRepo: InMemoryInventoryCostPriceSnapshotRepository
    private lateinit var adjustmentRepo: InMemoryInventoryCostAdjustmentRepository
    private lateinit var varianceRepo: InMemoryCostVarianceEntryRepository
    private lateinit var periodRepo: InMemoryCostAccountingPeriodRepository
    private lateinit var periodSnapshotRepo: InMemoryInventoryCostPeriodSnapshotRepository
    private lateinit var auditRepo: InMemoryInventoryCostAuditLogRepository
    private lateinit var auditService: InventoryCostAuditService
    private lateinit var periodService: CostAccountingPeriodService
    private lateinit var rebuilder: InventoryCostProjectionRebuilder
    private lateinit var commandHandler: InventoryCostCommandHandler
    private lateinit var adjustmentService: InventoryCostAdjustmentService
    private lateinit var queryService: InventoryCostQueryService
    private lateinit var events: MutableList<DomainEvent<*, *>>

    @BeforeEach
    fun setUp() {
        ledgerRepo = InMemoryInventoryCostLedgerRepository()
        snapshotRepo = InMemoryInventoryCostSnapshotRepository()
        priceSnapshotRepo = InMemoryInventoryCostPriceSnapshotRepository()
        adjustmentRepo = InMemoryInventoryCostAdjustmentRepository()
        varianceRepo = InMemoryCostVarianceEntryRepository()
        periodRepo = InMemoryCostAccountingPeriodRepository()
        periodSnapshotRepo = InMemoryInventoryCostPeriodSnapshotRepository()
        auditRepo = InMemoryInventoryCostAuditLogRepository()
        val lockRegistry = AggregateLockRegistry()
        val meterRegistry = SimpleMeterRegistry()
        events = mutableListOf()
        val publisher = object : EventPublisher {
            override val isTransactional: Boolean = true
            override fun publish(event: DomainEvent<*, *>) {
                events.add(event)
            }
        }
        auditService = InventoryCostAuditService(auditRepo, ObjectMapper())
        periodService = CostAccountingPeriodService(
            periodRepo, periodSnapshotRepo, snapshotRepo, ledgerRepo, auditService, lockRegistry,
        )
        rebuilder = InventoryCostProjectionRebuilder(
            ledgerRepo, snapshotRepo, priceSnapshotRepo, periodSnapshotRepo, varianceRepo, auditService, lockRegistry, meterRegistry,
        )
        commandHandler = InventoryCostCommandHandler(
            ledgerRepo, snapshotRepo, priceSnapshotRepo, varianceRepo,
            InMemoryTransferInTransitCostRepository(), auditService, lockRegistry,
            NoOpInventoryBaseFinanceClient, publisher, meterRegistry,
        )
        adjustmentService = InventoryCostAdjustmentService(
            ledgerRepo, snapshotRepo, priceSnapshotRepo, adjustmentRepo, varianceRepo,
            auditService, periodService, rebuilder, lockRegistry, publisher, meterRegistry,
        )
        queryService = InventoryCostQueryService(
            snapshotRepo, ledgerRepo, varianceRepo, InMemoryTransferInTransitCostRepository(), priceSnapshotRepo, adjustmentRepo,
        )
    }

    @Test
    fun `scenario 3 proportional blue deduction and scenario 4 zero stock supplement match exact formulas`() {
        val inbound = commandHandler.recordInboundCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-3",
            quantity = 100,
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-3",
            idempotencyKey = "IB-3",
            unitCostBase = BigDecimal("100.00"),
            occurredAt = LocalDateTime.of(2026, 12, 1, 10, 0),
        )
        commandHandler.recordOutboundCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-3",
            quantity = 90,
            entryType = CostLedgerEntryType.SALES_OUTBOUND,
            sourceDocType = "OUTBOUND_ORDER",
            sourceDocCode = "OB-3",
            idempotencyKey = "OB-3",
            occurredAt = LocalDateTime.of(2026, 12, 2, 10, 0),
        )

        // dryRun 试算不落库
        val preview = adjustmentService.applyBlueAdjustment(
            BlueCostAdjustmentRequest(
                adjustmentCode = "BADJ-DRY",
                warehouseCode = "WH-1",
                skuCode = "SKU-3",
                adjustmentType = CostAdjustmentType.BLUE_DEDUCTION,
                deltaCostBase = BigDecimal("-1500.00"),
                allocationStrategy = CostSnapshotAllocationStrategy.PROPORTIONAL_ON_HAND,
                targetLedgerId = inbound.ledger.id,
                originalBatchQty = 100,
                reasonCode = "SUPPLIER_REBATE",
                reasonDetail = "供应商降价折让试算",
                dryRun = true,
            ),
        )
        assertThat(preview.dryRun).isTrue()
        assertThat(preview.absorbedCostBase).isEqualByComparingTo("-150.0000")
        assertThat(preview.soldPortionVarianceBase).isEqualByComparingTo("-1350.0000")
        assertThat(preview.after.totalCostBase).isEqualByComparingTo("850.0000")
        assertThat(preview.after.movingAvgUnitCost).isEqualByComparingTo("85.000000")
        assertThat(adjustmentRepo.findByAdjustmentCode("BADJ-DRY")).isNull()
        assertThat(snapshotRepo.findByWarehouseCodeAndSkuCode("WH-1", "SKU-3")!!.totalCostBase).isEqualByComparingTo("1000.0000")

        // 正式执行
        val applied = adjustmentService.applyBlueAdjustment(
            BlueCostAdjustmentRequest(
                adjustmentCode = "BADJ-REAL",
                warehouseCode = "WH-1",
                skuCode = "SKU-3",
                adjustmentType = CostAdjustmentType.BLUE_DEDUCTION,
                deltaCostBase = BigDecimal("-1500.00"),
                allocationStrategy = CostSnapshotAllocationStrategy.PROPORTIONAL_ON_HAND,
                targetLedgerId = inbound.ledger.id,
                originalBatchQty = 100,
                reasonCode = "SUPPLIER_REBATE",
                reasonDetail = "供应商降价折让",
            ),
        )
        assertThat(applied.dryRun).isFalse()
        assertThat(snapshotRepo.findByWarehouseCodeAndSkuCode("WH-1", "SKU-3")!!.totalCostBase).isEqualByComparingTo("850.0000")
        assertThat(snapshotRepo.findByWarehouseCodeAndSkuCode("WH-1", "SKU-3")!!.movingAvgUnitCost).isEqualByComparingTo("85.000000")
        assertThat(
            varianceRepo.search("WH-1", "SKU-3", null, CostVarianceType.SOLD_PORTION_VARIANCE, PageRequest.of(0, 10)).content[0].amountBase,
        ).isEqualByComparingTo("-1350.0000")

        // 重复单号报 5048
        val dupEx = assertThrows(BusinessException::class.java) {
            adjustmentService.applyBlueAdjustment(
                BlueCostAdjustmentRequest(
                    adjustmentCode = "BADJ-REAL",
                    warehouseCode = "WH-1",
                    skuCode = "SKU-3",
                    adjustmentType = CostAdjustmentType.BLUE_DEDUCTION,
                    deltaCostBase = BigDecimal("-100.00"),
                    reasonCode = "DUP",
                    reasonDetail = "重复单号测试",
                ),
            )
        }
        assertThat(dupEx.code).isEqualTo(BusinessException.COST_ADJUSTMENT_DUPLICATE)

        // 场景 4：清仓至 0 后收到滞后关税蓝补 +300 -> 0 件挂 0 元，差异 +300
        commandHandler.recordOutboundCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-3",
            quantity = 10,
            entryType = CostLedgerEntryType.SALES_OUTBOUND,
            sourceDocType = "OUTBOUND_ORDER",
            sourceDocCode = "OB-4",
            idempotencyKey = "OB-4",
        )
        val zeroAdj = adjustmentService.applyBlueAdjustment(
            BlueCostAdjustmentRequest(
                adjustmentCode = "BADJ-ZERO",
                warehouseCode = "WH-1",
                skuCode = "SKU-3",
                adjustmentType = CostAdjustmentType.BLUE_SUPPLEMENT,
                deltaCostBase = BigDecimal("300.00"),
                allocationStrategy = CostSnapshotAllocationStrategy.ABSORB_ALL_WITH_FLOOR,
                reasonCode = "LATE_CUSTOMS",
                reasonDetail = "滞后关税到账",
            ),
        )
        assertThat(zeroAdj.absorbedCostBase).isEqualByComparingTo("0.0000")
        assertThat(zeroAdj.zeroStockVarianceBase).isEqualByComparingTo("300.0000")
        assertThat(snapshotRepo.findByWarehouseCodeAndSkuCode("WH-1", "SKU-3")!!.totalCostBase).isEqualByComparingTo("0.0000")
        assertThat(auditService.verifyChain("WH-1", "SKU-3").valid).isTrue()
    }

    @Test
    fun `scenario 5 atomic red-reverse-and-repost in RETROACTIVE_REPLAY builds epoch 2 and records -800 COGS variance`() {
        val wrongInbound = commandHandler.recordInboundCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-5",
            quantity = 100,
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-WRONG",
            idempotencyKey = "IB-WRONG",
            unitCostBase = BigDecimal("120.00"),
            occurredAt = LocalDateTime.of(2026, 12, 1, 9, 0),
        )
        commandHandler.recordOutboundCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-5",
            quantity = 40,
            entryType = CostLedgerEntryType.SALES_OUTBOUND,
            sourceDocType = "OUTBOUND_ORDER",
            sourceDocCode = "OB-5",
            idempotencyKey = "OB-5",
            occurredAt = LocalDateTime.of(2026, 12, 5, 9, 0),
        )

        // 先试算不落库
        val dry = adjustmentService.applyRedReverseAndRepost(
            RedReverseAndRepostRequest(
                adjustmentCode = "RR-DRY",
                targetLedgerId = wrongInbound.ledger.id!!,
                newQty = 100,
                newTotalCostBase = BigDecimal("10000.00"),
                mode = CostAdjustmentMode.RETROACTIVE_REPLAY,
                reasonCode = "PRICE_CORRECTION",
                reasonDetail = "纠错试算",
                dryRun = true,
            ),
        )
        assertThat(dry.dryRun).isTrue()
        assertThat(dry.newProjectionEpoch).isEqualTo(2L)
        assertThat(dry.after.totalCostBase).isEqualByComparingTo("6000.0000")
        assertThat(dry.after.movingAvgUnitCost).isEqualByComparingTo("100.000000")

        // 正式原子红冲 + 蓝补重放
        val result = adjustmentService.applyRedReverseAndRepost(
            RedReverseAndRepostRequest(
                adjustmentCode = "RR-5",
                targetLedgerId = wrongInbound.ledger.id!!,
                newQty = 100,
                newTotalCostBase = BigDecimal("10000.00"),
                mode = CostAdjustmentMode.RETROACTIVE_REPLAY,
                reasonCode = "PRICE_CORRECTION",
                reasonDetail = "入库价 120 误录更正为 100",
            ),
        )
        assertThat(result.batchAdjustCode).isNotBlank()
        assertThat(result.newProjectionEpoch).isEqualTo(2L)
        assertThat(result.after.onHandQty).isEqualTo(60)
        assertThat(result.after.totalCostBase).isEqualByComparingTo("6000.0000")
        assertThat(result.after.movingAvgUnitCost).isEqualByComparingTo("100.000000")
        assertThat(result.retroactiveCogsAdjustmentBase).isEqualByComparingTo("-800.0000")

        // 旧 epoch=1 仅翻标不删除，新 epoch=2 active
        val epoch1 = priceSnapshotRepo.findByWarehouseCodeAndSkuCodeAndProjectionEpochOrderBySnapshotVersionAsc("WH-1", "SKU-5", 1L)
        assertThat(epoch1).isNotEmpty().allMatch { !it.isActive && it.supersededByEpoch == 2L }
        val epoch2 = priceSnapshotRepo.findByWarehouseCodeAndSkuCodeAndProjectionEpochOrderBySnapshotVersionAsc("WH-1", "SKU-5", 2L)
        assertThat(epoch2).isNotEmpty().allMatch { it.isActive }

        // Diff 与 As-Of 查询
        val diff = queryService.diffPriceSnapshots("WH-1", "SKU-5", 1L, 2L)
        assertThat(diff.fromFinalUnitCost).isEqualByComparingTo("120.000000")
        assertThat(diff.toFinalUnitCost).isEqualByComparingTo("100.000000")
        assertThat(diff.unitCostDiff).isEqualByComparingTo("-20.000000")
        assertThat(diff.totalCostDiff).isEqualByComparingTo("-1200.0000")
        assertThat(queryService.getPriceSnapshotAsOf("WH-1", "SKU-5", LocalDateTime.of(2026, 12, 10, 0, 0)).unitCostAfter)
            .isEqualByComparingTo("100.000000")

        // 重复红冲报 5046
        val dupRev = assertThrows(BusinessException::class.java) {
            adjustmentService.applyRedReversal(
                RedReversalRequest(
                    targetLedgerId = wrongInbound.ledger.id!!,
                    reasonCode = "DUP_REV",
                    reasonDetail = "重复红冲",
                ),
            )
        }
        assertThat(dupRev.code).isEqualTo(BusinessException.COST_ALREADY_REVERSED)

        // 关账后禁止 RETROACTIVE_REPLAY（5049）
        periodService.closePeriod("2026-12")
        val closedEx = assertThrows(BusinessException::class.java) {
            adjustmentService.applyBlueAdjustment(
                BlueCostAdjustmentRequest(
                    warehouseCode = "WH-1",
                    skuCode = "SKU-5",
                    adjustmentType = CostAdjustmentType.BLUE_DEDUCTION,
                    deltaCostBase = BigDecimal("-100.00"),
                    mode = CostAdjustmentMode.RETROACTIVE_REPLAY,
                    targetLedgerId = wrongInbound.ledger.id,
                    reasonCode = "AFTER_CLOSE",
                    reasonDetail = "关账后试图重放",
                ),
            )
        }
        assertThat(closedEx.code).isEqualTo(BusinessException.COST_PERIOD_CLOSED)

        // 审计链完整有效
        assertThat(auditService.verifyChain("WH-1", "SKU-5").valid).isTrue()
        assertThat(events.filterIsInstance<InventoryCostChanged>()).isNotEmpty()
    }

    @Test
    fun `manual revaluation and validation errors work properly`() {
        commandHandler.recordInboundCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-REV",
            quantity = 10,
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-REV",
            idempotencyKey = "IB-REV",
            unitCostBase = BigDecimal("50.00"),
        )
        val byUnit = adjustmentService.applyManualRevaluation(
            ManualRevaluationRequest(
                warehouseCode = "WH-1",
                skuCode = "SKU-REV",
                targetUnitCost = BigDecimal("60.00"),
                reasonCode = "STOCKTAKE",
                reasonDetail = "盘点重估上调",
            ),
        )
        assertThat(byUnit.deltaCostBase).isEqualByComparingTo("100.0000")
        assertThat(byUnit.after.totalCostBase).isEqualByComparingTo("600.0000")
        assertThat(byUnit.after.movingAvgUnitCost).isEqualByComparingTo("60.000000")

        val byTotal = adjustmentService.applyManualRevaluation(
            ManualRevaluationRequest(
                warehouseCode = "WH-1",
                skuCode = "SKU-REV",
                targetTotalCostBase = BigDecimal("550.00"),
                reasonCode = "STOCKTAKE",
                reasonDetail = "盘点重估下调",
            ),
        )
        assertThat(byTotal.deltaCostBase).isEqualByComparingTo("-50.0000")
        assertThat(byTotal.after.movingAvgUnitCost).isEqualByComparingTo("55.000000")

        val missingLedger = assertThrows(BusinessException::class.java) {
            adjustmentService.applyRedReversal(
                RedReversalRequest(targetLedgerId = 9999L, reasonCode = "X", reasonDetail = "Y"),
            )
        }
        assertThat(missingLedger.code).isEqualTo(BusinessException.COST_LEDGER_NOT_FOUND)

        val invalidBlue = assertThrows(BusinessException::class.java) {
            adjustmentService.applyBlueAdjustment(
                BlueCostAdjustmentRequest(
                    warehouseCode = "WH-1",
                    skuCode = "SKU-REV",
                    adjustmentType = CostAdjustmentType.BLUE_DEDUCTION,
                    deltaCostBase = BigDecimal("10.00"),
                    reasonCode = "X",
                    reasonDetail = "蓝减正数非法",
                ),
            )
        }
        assertThat(invalidBlue.code).isEqualTo(BusinessException.COST_ADJUSTMENT_INVALID)

        val noChange = assertThrows(BusinessException::class.java) {
            adjustmentService.applyManualRevaluation(
                ManualRevaluationRequest(
                    warehouseCode = "WH-1",
                    skuCode = "SKU-REV",
                    targetTotalCostBase = BigDecimal("550.00"),
                    reasonCode = "NOOP",
                    reasonDetail = "无差异重估",
                ),
            )
        }
        assertThat(noChange.code).isEqualTo(BusinessException.COST_ADJUSTMENT_INVALID)
    }
}
