package cc.miaooo.waves.inventory.consumer

import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.event.PurchaseCostAdjusted
import cc.miaooo.waves.common.event.PurchaseCostAdjustedPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.repository.InMemoryCostAccountingPeriodRepository
import cc.miaooo.waves.inventory.repository.InMemoryCostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostAdjustmentRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostAuditLogRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostPeriodSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostPriceSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryTransferInTransitCostRepository
import cc.miaooo.waves.inventory.service.AggregateLockRegistry
import cc.miaooo.waves.inventory.service.CostAccountingPeriodService
import cc.miaooo.waves.inventory.service.InventoryCostAdjustmentService
import cc.miaooo.waves.inventory.service.InventoryCostAuditService
import cc.miaooo.waves.inventory.service.InventoryCostCommandHandler
import cc.miaooo.waves.inventory.service.InventoryCostProjectionRebuilder
import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class PurchaseCostAdjustedConsumerTest {

    private lateinit var ledgerRepo: InMemoryInventoryCostLedgerRepository
    private lateinit var snapshotRepo: InMemoryInventoryCostSnapshotRepository
    private lateinit var adjustmentRepo: InMemoryInventoryCostAdjustmentRepository
    private lateinit var commandHandler: InventoryCostCommandHandler
    private lateinit var consumer: PurchaseCostAdjustedConsumer

    @BeforeEach
    fun setUp() {
        ledgerRepo = InMemoryInventoryCostLedgerRepository()
        snapshotRepo = InMemoryInventoryCostSnapshotRepository()
        adjustmentRepo = InMemoryInventoryCostAdjustmentRepository()
        val priceRepo = InMemoryInventoryCostPriceSnapshotRepository()
        val varianceRepo = InMemoryCostVarianceEntryRepository()
        val periodRepo = InMemoryCostAccountingPeriodRepository()
        val periodSnapRepo = InMemoryInventoryCostPeriodSnapshotRepository()
        val auditService = InventoryCostAuditService(InMemoryInventoryCostAuditLogRepository(), ObjectMapper())
        val lockRegistry = AggregateLockRegistry()
        val periodService = CostAccountingPeriodService(periodRepo, periodSnapRepo, snapshotRepo, ledgerRepo, auditService, lockRegistry)
        val rebuilder = InventoryCostProjectionRebuilder(ledgerRepo, snapshotRepo, priceRepo, periodSnapRepo, varianceRepo, auditService, lockRegistry)
        commandHandler = InventoryCostCommandHandler(
            ledgerRepo, snapshotRepo, priceRepo, varianceRepo, InMemoryTransferInTransitCostRepository(), auditService, lockRegistry,
        )
        val adjustmentService = InventoryCostAdjustmentService(
            ledgerRepo, snapshotRepo, priceRepo, adjustmentRepo, varianceRepo, auditService, periodService, rebuilder, lockRegistry,
        )
        consumer = PurchaseCostAdjustedConsumer(adjustmentRepo, ledgerRepo, adjustmentService)
    }

    @Test
    fun `consumes BLUE_DEDUCTION, BLUE_SUPPLEMENT, RED_REVERSAL idempotently and rejects MANUAL_REVALUATION`() {
        commandHandler.recordInboundCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-1",
            quantity = 10,
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-RO-1",
            idempotencyKey = "IB-RO-1",
            unitCostBase = BigDecimal("100.00"),
        )

        val blueDed = PurchaseCostAdjusted(
            aggregateId = "WH-1:SKU-1",
            payload = PurchaseCostAdjustedPayload(
                adjustmentCode = "PPA-1",
                purchaseOrderCode = "PO-1",
                receiveOrderCode = "RO-1",
                sourceInboundCode = "IB-RO-1",
                warehouseCode = "WH-1",
                skuCode = "SKU-1",
                adjustmentType = CostAdjustmentType.BLUE_DEDUCTION,
                snapshotMode = CostAdjustmentMode.PROSPECTIVE_CURRENT,
                originalBatchQty = 10,
                deltaQty = 0,
                deltaCostBase = BigDecimal("-100.00"),
                reasonCode = "REBATE",
                reasonDetail = "供应商降价",
                operatorId = "buyer-1",
            ),
        )
        consumer.onPurchaseCostAdjusted(blueDed)
        // 重复投递幂等跳过
        consumer.onPurchaseCostAdjusted(blueDed)
        assertThat(snapshotRepo.findByWarehouseCodeAndSkuCode("WH-1", "SKU-1")!!.totalCostBase)
            .isEqualByComparingTo("900.0000")

        consumer.onPurchaseCostAdjusted(
            PurchaseCostAdjusted(
                aggregateId = "WH-1:SKU-1",
                payload = blueDed.payload.copy(
                    adjustmentCode = "PPA-2",
                    adjustmentType = CostAdjustmentType.BLUE_SUPPLEMENT,
                    deltaCostBase = BigDecimal("50.00"),
                ),
            ),
        )
        assertThat(snapshotRepo.findByWarehouseCodeAndSkuCode("WH-1", "SKU-1")!!.totalCostBase)
            .isEqualByComparingTo("950.0000")

        consumer.onPurchaseCostAdjusted(
            PurchaseCostAdjusted(
                aggregateId = "WH-1:SKU-1",
                payload = blueDed.payload.copy(
                    adjustmentCode = "PPA-3",
                    adjustmentType = CostAdjustmentType.RED_REVERSAL,
                    deltaQty = -10,
                    deltaCostBase = BigDecimal("-1000.00"),
                ),
            ),
        )
        assertThat(snapshotRepo.findByWarehouseCodeAndSkuCode("WH-1", "SKU-1")!!.onHandQty).isEqualTo(0)
        assertThat(snapshotRepo.findByWarehouseCodeAndSkuCode("WH-1", "SKU-1")!!.totalCostBase)
            .isEqualByComparingTo("0.0000")

        val badEx = assertThrows(BusinessException::class.java) {
            consumer.onPurchaseCostAdjusted(
                PurchaseCostAdjusted(
                    aggregateId = "WH-1:SKU-1",
                    payload = blueDed.payload.copy(
                        adjustmentCode = "PPA-BAD",
                        adjustmentType = CostAdjustmentType.MANUAL_REVALUATION,
                    ),
                ),
            )
        }
        assertThat(badEx.code).isEqualTo(BusinessException.COST_ADJUSTMENT_INVALID)
    }
}
