package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.InventoryCostChanged
import cc.miaooo.waves.common.event.ShipmentBoxPayload
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import cc.miaooo.waves.inventory.repository.InMemoryCostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostAuditLogRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostLedgerRepository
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
import java.time.LocalDate
import java.time.LocalDateTime

class InventoryCostCommandHandlerTest {

    private lateinit var ledgerRepo: InMemoryInventoryCostLedgerRepository
    private lateinit var snapshotRepo: InMemoryInventoryCostSnapshotRepository
    private lateinit var priceSnapshotRepo: InMemoryInventoryCostPriceSnapshotRepository
    private lateinit var varianceRepo: InMemoryCostVarianceEntryRepository
    private lateinit var transitRepo: InMemoryTransferInTransitCostRepository
    private lateinit var auditRepo: InMemoryInventoryCostAuditLogRepository
    private lateinit var auditService: InventoryCostAuditService
    private lateinit var publishedEvents: MutableList<DomainEvent<*, *>>
    private lateinit var eventPublisher: EventPublisher
    private lateinit var meterRegistry: SimpleMeterRegistry
    private lateinit var baseFinanceClient: InventoryBaseFinanceClient
    private lateinit var handler: InventoryCostCommandHandler

    @BeforeEach
    fun setUp() {
        ledgerRepo = InMemoryInventoryCostLedgerRepository()
        snapshotRepo = InMemoryInventoryCostSnapshotRepository()
        priceSnapshotRepo = InMemoryInventoryCostPriceSnapshotRepository()
        varianceRepo = InMemoryCostVarianceEntryRepository()
        transitRepo = InMemoryTransferInTransitCostRepository()
        auditRepo = InMemoryInventoryCostAuditLogRepository()
        auditService = InventoryCostAuditService(auditRepo, ObjectMapper())
        publishedEvents = mutableListOf()
        eventPublisher = object : EventPublisher {
            override val isTransactional: Boolean = true
            override fun publish(event: DomainEvent<*, *>) {
                publishedEvents.add(event)
            }
        }
        meterRegistry = SimpleMeterRegistry()
        baseFinanceClient = object : InventoryBaseFinanceClient {
            override val baseCurrency: String = "CNY"
            override fun resolveRate(fromCurrency: String, toCurrency: String, asOfDate: LocalDate): BigDecimal =
                when (InventoryBaseFinanceClient.normalizeCurrency(fromCurrency)) {
                    "USD" -> BigDecimal("7.200000")
                    else -> InventoryBaseFinanceClient.IDENTITY_RATE
                }
        }
        handler = InventoryCostCommandHandler(
            ledgerRepository = ledgerRepo,
            snapshotRepository = snapshotRepo,
            priceSnapshotRepository = priceSnapshotRepo,
            varianceRepository = varianceRepo,
            transitCostRepository = transitRepo,
            auditService = auditService,
            aggregateLockRegistry = AggregateLockRegistry(),
            baseFinanceClient = baseFinanceClient,
            eventPublisher = eventPublisher,
            meterRegistry = meterRegistry,
        )
    }

    @Test
    fun `purchase inbound posts WAC, missing cost records variance, and duplicate key is idempotent`() {
        val first = handler.recordInboundCost(
            warehouseCode = "WH-SRC",
            skuCode = "SKU-1",
            quantity = 10,
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-1",
            idempotencyKey = "IB:IB-1:0:SKU-1",
            unitCostBase = BigDecimal("50.00"),
            occurredAt = LocalDateTime.of(2026, 12, 19, 10, 0),
        )
        assertThat(first.idempotentHit).isFalse()
        assertThat(first.snapshot.onHandQty).isEqualTo(10)
        assertThat(first.snapshot.totalCostBase).isEqualByComparingTo("500.0000")
        assertThat(first.snapshot.movingAvgUnitCost).isEqualByComparingTo("50.000000")

        // 幂等重复投递不重复写流水
        val dup = handler.recordInboundCost(
            warehouseCode = "WH-SRC",
            skuCode = "SKU-1",
            quantity = 10,
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-1",
            idempotencyKey = "IB:IB-1:0:SKU-1",
            unitCostBase = BigDecimal("50.00"),
        )
        assertThat(dup.idempotentHit).isTrue()
        assertThat(ledgerRepo.findByWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc("WH-SRC", "SKU-1")).hasSize(1)

        // 缺少成本的采购入库回退为 0 并记录 MISSING_COST_BASIS 差异
        handler.recordInboundCost(
            warehouseCode = "WH-SRC",
            skuCode = "SKU-1",
            quantity = 10,
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-2",
            idempotencyKey = "IB:IB-2:0:SKU-1",
            occurredAt = LocalDateTime.of(2026, 12, 19, 11, 0),
        )
        val snap = snapshotRepo.findByWarehouseCodeAndSkuCode("WH-SRC", "SKU-1")!!
        assertThat(snap.onHandQty).isEqualTo(20)
        assertThat(snap.totalCostBase).isEqualByComparingTo("500.0000")
        assertThat(snap.movingAvgUnitCost).isEqualByComparingTo("25.000000")

        val variances = varianceRepo.search("WH-SRC", "SKU-1", null, CostVarianceType.MISSING_COST_BASIS, PageRequest.of(0, 10))
        assertThat(variances.totalElements).isEqualTo(1)
        assertThat(priceSnapshotRepo.listActiveByWarehouseAndSku("WH-SRC", "SKU-1")).hasSize(2)
        assertThat(publishedEvents.filterIsInstance<InventoryCostChanged>()).hasSize(2)
        assertThat(meterRegistry.get("waves_inventory_cost_command_total").tags("entry_type", "PURCHASE_INBOUND", "warehouse", "WH-SRC").counter().count()).isEqualTo(2.0)
    }

    @Test
    fun `sales outbound clearance, purchase return variance, and manual adjustments update ledger and audit chain`() {
        handler.recordInboundCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-2",
            quantity = 10,
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-10",
            idempotencyKey = "IB-10",
            totalCostBase = BigDecimal("1000.00"),
        )
        // 采购退货 2 件，退货成本 260（高于均价 200），余额 8 件 740
        val ret = handler.recordPurchaseReturnCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-2",
            quantity = 2,
            sourceDocType = "OUTBOUND_ORDER",
            sourceDocCode = "OB-RET-1",
            idempotencyKey = "OB-RET-1",
            unitCostBase = BigDecimal("130.00"),
        )
        assertThat(ret.snapshot.onHandQty).isEqualTo(8)
        assertThat(ret.snapshot.totalCostBase).isEqualByComparingTo("740.0000")

        // 手工盘盈 +2（未传成本，按当前均价 92.50 -> +185.00）
        val adjIn = handler.recordAdjustmentCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-2",
            delta = 2,
            referenceCode = "ADJ-IN-1",
            referenceType = "MANUAL",
        )
        assertThat(adjIn.snapshot.onHandQty).isEqualTo(10)
        assertThat(adjIn.snapshot.totalCostBase).isEqualByComparingTo("925.0000")

        // 手工盘亏 -10 清仓
        val adjOut = handler.recordAdjustmentCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-2",
            delta = -10,
            referenceCode = "ADJ-OUT-1",
            referenceType = "MANUAL",
        )
        assertThat(adjOut.snapshot.onHandQty).isEqualTo(0)
        assertThat(adjOut.snapshot.totalCostBase).isEqualByComparingTo("0.0000")

        // 审计链完整校验通过
        val verified = auditService.verifyChain("WH-1", "SKU-2")
        assertThat(verified.valid).isTrue()
        assertThat(verified.recordCount).isEqualTo(4)

        // 篡改 recordHash 应检出
        val logs = auditRepo.findByWarehouseAndSkuOrderByIdAsc("WH-1", "SKU-2")
        val originalHash = logs[1].recordHash
        logs[1].recordHash = "tampered"
        assertThat(auditService.verifyChain("WH-1", "SKU-2").valid).isFalse()
        assertThat(auditService.verifyChain("WH-1", "SKU-2").brokenAtAuditCode).isEqualTo(logs[1].auditCode)

        // 恢复后篡改 prevHash 也应检出
        logs[1].recordHash = originalHash
        logs[2].prevHash = "bad-prev"
        assertThat(auditService.verifyChain("WH-1", "SKU-2").valid).isFalse()
    }

    @Test
    fun `transfer out accumulates across transfer orders sharing one shipment and capitalizes USD freight on arrival`() {
        // 源仓入库 SKU-A 10@100=1000, SKU-B 10@50=500
        handler.recordInboundCost(
            warehouseCode = "WH-SRC",
            skuCode = "SKU-A",
            quantity = 10,
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-S-A",
            idempotencyKey = "IB-S-A",
            unitCostBase = BigDecimal("100.00"),
        )
        handler.recordInboundCost(
            warehouseCode = "WH-SRC",
            skuCode = "SKU-B",
            quantity = 10,
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-S-B",
            idempotencyKey = "IB-S-B",
            unitCostBase = BigDecimal("50.00"),
        )

        // 两张调拨单共享同一个 MPS-100 发运 SKU-A（3 件 + 2 件 = 5 件 @ 100 = 500）与 SKU-B（5 件 @ 50 = 250）
        handler.recordTransferOutCost("WH-SRC", "WH-DST", "TO-1", "MPS-100", "OB-TO-1", "SKU-A", 3, "OUT-1")
        handler.recordTransferOutCost("WH-SRC", "WH-DST", "TO-2", "MPS-100", "OB-TO-2", "SKU-A", 2, "OUT-2")
        handler.recordTransferOutCost("WH-SRC", "WH-DST", "TO-1", "MPS-100", "OB-TO-1", "SKU-B", 5, "OUT-3")

        val transitA = transitRepo.findByShipmentCodeAndSkuCode("MPS-100", "SKU-A")!!
        assertThat(transitA.quantity).isEqualTo(5)
        assertThat(transitA.goodsCostBase).isEqualByComparingTo("500.0000")
        assertThat(transitA.status).isEqualTo(TransferTransitCostStatus.IN_TRANSIT)

        // 缺少在途记录时抛出 5051 可重试异常
        val missingEx = assertThrows(BusinessException::class.java) {
            handler.verifyTransitRecordsPresent("MPS-100", listOf("SKU-A", "SKU-MISSING"))
        }
        assertThat(missingEx.code).isEqualTo(BusinessException.COST_TRANSIT_RECORD_MISSING)

        // 货件签收：头程运费 USD 10 -> 汇率 7.2 = CNY 72.0000，按货值 500:250 (2:1) 分配 -> A=48, B=24
        handler.capitalizeFromShipmentPayload(
            inboundOrderCode = "IB-MPS-MPS-100",
            payload = ShipmentCompletedPayload(
                shipmentCode = "MPS-100",
                destinationWarehouseCode = "WH-DST",
                boxes = listOf(
                    ShipmentBoxPayload(
                        boxCode = "BOX-1",
                        transferOrderCode = "TO-1",
                        items = listOf(TransferItemSnapshot("SKU-A", 3), TransferItemSnapshot("SKU-B", 5)),
                    ),
                    ShipmentBoxPayload(
                        boxCode = "BOX-2",
                        transferOrderCode = "TO-2",
                        items = listOf(TransferItemSnapshot("SKU-A", 2)),
                    ),
                ),
                freight = BigDecimal("10.00"),
                freightCurrency = "USD",
            ),
        )

        val dstA = snapshotRepo.findByWarehouseCodeAndSkuCode("WH-DST", "SKU-A")!!
        assertThat(dstA.onHandQty).isEqualTo(5)
        assertThat(dstA.totalCostBase).isEqualByComparingTo("548.0000")
        assertThat(dstA.movingAvgUnitCost).isEqualByComparingTo("109.600000")

        val dstB = snapshotRepo.findByWarehouseCodeAndSkuCode("WH-DST", "SKU-B")!!
        assertThat(dstB.onHandQty).isEqualTo(5)
        assertThat(dstB.totalCostBase).isEqualByComparingTo("274.0000")
        assertThat(dstB.movingAvgUnitCost).isEqualByComparingTo("54.800000")

        val capA = transitRepo.findByShipmentCodeAndSkuCode("MPS-100", "SKU-A")!!
        assertThat(capA.status).isEqualTo(TransferTransitCostStatus.CAPITALIZED)
        assertThat(capA.allocatedFreightBase).isEqualByComparingTo("48.0000")
        assertThat(capA.inboundOrderCode).isEqualTo("IB-MPS-MPS-100")

        // 手工调拨入库无在途记录 -> 平滑回退过账不抛 5051
        handler.capitalizeTransferShipment(
            inboundOrderCode = "IB-MANUAL-TR",
            destinationWarehouseCode = "WH-DST",
            shipmentCode = "MANUAL-SHIP-1",
            items = listOf("SKU-C" to 4),
            fromShipmentEvent = false,
        )
        assertThat(snapshotRepo.findByWarehouseCodeAndSkuCode("WH-DST", "SKU-C")?.onHandQty).isEqualTo(4)
    }
}
