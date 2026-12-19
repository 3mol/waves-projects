package cc.miaooo.waves.inventory.consumer

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.common.enum.InboundSourceType
import cc.miaooo.waves.common.event.ShipmentBoxPayload
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.inventory.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.InboundOrderItemRequest
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import cc.miaooo.waves.inventory.repository.InMemoryCostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInboundOrderRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostAuditLogRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostPriceSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryTransactionRepository
import cc.miaooo.waves.inventory.repository.InMemoryTransferInTransitCostRepository
import cc.miaooo.waves.inventory.repository.InMemoryWarehouseRepository
import cc.miaooo.waves.inventory.service.AggregateLockRegistry
import cc.miaooo.waves.inventory.service.InboundOrderService
import cc.miaooo.waves.inventory.service.InventoryCostAuditService
import cc.miaooo.waves.inventory.service.InventoryCostCommandHandler
import cc.miaooo.waves.inventory.service.InventoryService
import cc.miaooo.waves.inventory.service.WarehouseService
import com.fasterxml.jackson.databind.ObjectMapper
import java.math.BigDecimal
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.junit.jupiter.MockitoExtension

@ExtendWith(MockitoExtension::class)
class ShipmentCompletedConsumerTest {

    @Mock
    private lateinit var goodsFeignClient: GoodsFeignClient

    private lateinit var inventoryService: InventoryService
    private lateinit var inboundOrderService: InboundOrderService
    private lateinit var consumer: ShipmentCompletedConsumer

    @BeforeEach
    fun setUp() {
        val warehouseService = WarehouseService(InMemoryWarehouseRepository())
        warehouseService.create(CreateWarehouseRequest(code = "WH-DST", name = "目的仓"))

        inventoryService = InventoryService(
            InMemoryInventoryRepository(),
            InMemoryInventoryTransactionRepository(),
        )
        inboundOrderService = InboundOrderService(
            warehouseService,
            inventoryService,
            goodsFeignClient,
            InMemoryInboundOrderRepository(),
        )
        consumer = ShipmentCompletedConsumer(inboundOrderService)
    }

    @Test
    fun `first ShipmentCompleted confirms inbound order and duplicate delivery is idempotent while confirm remains strict`() {
        Mockito.`when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.success(listOf(SkuClientResponse(skuCode = "SKU-1"))),
        )

        val shipmentCode = "MPS-001"
        val inboundCode = "IB-MPS-$shipmentCode"
        inboundOrderService.create(
            CreateInboundOrderRequest(
                inboundOrderCode = inboundCode,
                warehouseCode = "WH-DST",
                sourceType = InboundSourceType.TRANSFER,
                sourceCode = shipmentCode,
                items = listOf(InboundOrderItemRequest("SKU-1", 10)),
            ),
        )

        val beforeConfirm = inventoryService.find("WH-DST", "SKU-1")!!
        assertThat(beforeConfirm.inTransitQty).isEqualTo(10)
        assertThat(beforeConfirm.availableQty).isEqualTo(0)

        val event = ShipmentCompleted(
            aggregateId = shipmentCode,
            payload = ShipmentCompletedPayload(
                shipmentCode = shipmentCode,
                destinationWarehouseCode = "WH-DST",
                boxes = emptyList(),
            ),
        )

        // 首次消费：在途转可用，入库单变更为 CONFIRMED
        consumer.onShipmentCompleted(event)
        val afterFirst = inventoryService.find("WH-DST", "SKU-1")!!
        assertThat(afterFirst.inTransitQty).isEqualTo(0)
        assertThat(afterFirst.availableQty).isEqualTo(10)
        assertThat(inboundOrderService.getByCode(inboundCode).status).isEqualTo(InboundOrderStatus.CONFIRMED)
        val txCountAfterFirst = inventoryService.listTransactions("WH-DST", "SKU-1").size

        // 重复投递：幂等跳过，不抛 IB_STATUS_INVALID，不重复入账
        consumer.onShipmentCompleted(event)
        val afterSecond = inventoryService.find("WH-DST", "SKU-1")!!
        assertThat(afterSecond.inTransitQty).isEqualTo(0)
        assertThat(afterSecond.availableQty).isEqualTo(10)
        assertThat(inventoryService.listTransactions("WH-DST", "SKU-1")).hasSize(txCountAfterFirst)

        // REST 直调 confirm 仍保持严格状态校验（5012）
        val ex = assertThrows(BusinessException::class.java) {
            inboundOrderService.confirm(inboundCode)
        }
        assertThat(ex.code).isEqualTo(BusinessException.IB_STATUS_INVALID)
    }

    @Test
    fun `missing transit cost throws 5051 before mutating stock, then succeeds with freight capitalization once transit arrives`() {
        Mockito.`when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.success(listOf(SkuClientResponse(skuCode = "SKU-1"))),
        )
        val snapshotRepo = InMemoryInventoryCostSnapshotRepository()
        val transitRepo = InMemoryTransferInTransitCostRepository()
        val costHandler = InventoryCostCommandHandler(
            ledgerRepository = InMemoryInventoryCostLedgerRepository(),
            snapshotRepository = snapshotRepo,
            priceSnapshotRepository = InMemoryInventoryCostPriceSnapshotRepository(),
            varianceRepository = InMemoryCostVarianceEntryRepository(),
            transitCostRepository = transitRepo,
            auditService = InventoryCostAuditService(InMemoryInventoryCostAuditLogRepository(), ObjectMapper()),
            aggregateLockRegistry = AggregateLockRegistry(),
        )
        val warehouseService = WarehouseService(InMemoryWarehouseRepository()).apply {
            create(CreateWarehouseRequest(code = "WH-DST", name = "目的仓"))
        }
        val invService = InventoryService(InMemoryInventoryRepository(), InMemoryInventoryTransactionRepository())
        val ibService = InboundOrderService(
            warehouseService, invService, goodsFeignClient, InMemoryInboundOrderRepository(), costHandler,
        )
        val localConsumer = ShipmentCompletedConsumer(ibService)

        val shipmentCode = "MPS-COST-1"
        val inboundCode = "IB-MPS-$shipmentCode"
        ibService.create(
            CreateInboundOrderRequest(
                inboundOrderCode = inboundCode,
                warehouseCode = "WH-DST",
                sourceType = InboundSourceType.TRANSFER,
                sourceCode = shipmentCode,
                items = listOf(InboundOrderItemRequest("SKU-1", 5)),
            ),
        )

        val event = ShipmentCompleted(
            aggregateId = shipmentCode,
            payload = ShipmentCompletedPayload(
                shipmentCode = shipmentCode,
                destinationWarehouseCode = "WH-DST",
                boxes = listOf(
                    ShipmentBoxPayload(
                        boxCode = "BOX-1",
                        transferOrderCode = "TO-1",
                        items = listOf(TransferItemSnapshot("SKU-1", 5)),
                    ),
                ),
                freight = BigDecimal("25.00"),
                freightCurrency = "CNY",
            ),
        )

        // 在途记录尚未到达：快速失败 5051，物理库存与入库单状态均未被污染
        val ex = assertThrows(BusinessException::class.java) {
            localConsumer.onShipmentCompleted(event)
        }
        assertThat(ex.code).isEqualTo(BusinessException.COST_TRANSIT_RECORD_MISSING)
        assertThat(invService.find("WH-DST", "SKU-1")!!.inTransitQty).isEqualTo(5)
        assertThat(invService.find("WH-DST", "SKU-1")!!.availableQty).isEqualTo(0)
        assertThat(ibService.getByCode(inboundCode).status).isEqualTo(InboundOrderStatus.PROCESSING)

        // 模拟源仓调拨出库挂账完成（5 件货值 500.00）
        costHandler.recordInboundCost(
            warehouseCode = "WH-SRC",
            skuCode = "SKU-1",
            quantity = 5,
            entryType = cc.miaooo.waves.common.enum.CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-SRC",
            idempotencyKey = "IB-SRC",
            unitCostBase = BigDecimal("100.00"),
        )
        costHandler.recordTransferOutCost(
            fromWarehouseCode = "WH-SRC",
            toWarehouseCode = "WH-DST",
            transferOrderCode = "TO-1",
            shipmentCode = shipmentCode,
            outboundOrderCode = "OB-TO-1",
            skuCode = "SKU-1",
            quantity = 5,
            idempotencyKey = "OB-TO-1",
        )

        // 重试消费：成功入库并资本化运费 500 + 25 = 525
        localConsumer.onShipmentCompleted(event)
        assertThat(invService.find("WH-DST", "SKU-1")!!.inTransitQty).isEqualTo(0)
        assertThat(invService.find("WH-DST", "SKU-1")!!.availableQty).isEqualTo(5)
        assertThat(ibService.getByCode(inboundCode).status).isEqualTo(InboundOrderStatus.CONFIRMED)
        assertThat(snapshotRepo.findByWarehouseCodeAndSkuCode("WH-DST", "SKU-1")!!.totalCostBase)
            .isEqualByComparingTo("525.0000")
        assertThat(transitRepo.findByShipmentCodeAndSkuCode(shipmentCode, "SKU-1")!!.status)
            .isEqualTo(TransferTransitCostStatus.CAPITALIZED)
    }
}
