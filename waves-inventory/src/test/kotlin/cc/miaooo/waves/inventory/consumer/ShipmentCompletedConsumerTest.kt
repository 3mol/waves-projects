package cc.miaooo.waves.inventory.consumer

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.common.enum.InboundSourceType
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.inventory.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.InboundOrderItemRequest
import cc.miaooo.waves.inventory.repository.InMemoryInboundOrderRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryTransactionRepository
import cc.miaooo.waves.inventory.repository.InMemoryWarehouseRepository
import cc.miaooo.waves.inventory.service.InboundOrderService
import cc.miaooo.waves.inventory.service.InventoryService
import cc.miaooo.waves.inventory.service.WarehouseService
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
}
