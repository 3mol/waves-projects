package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import cc.miaooo.waves.order.dto.CreateFulfillmentOrderRequest
import cc.miaooo.waves.order.dto.FulfillmentItemRequest
import cc.miaooo.waves.order.entity.SalesOrder
import cc.miaooo.waves.order.entity.SalesOrderItem
import cc.miaooo.waves.order.repository.InMemoryFulfillmentOrderRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal

/**
 * #23 验收：累计量并发——两个并发 FulfillmentOrder.create 不超订单量。
 * 订单量 10，两单各履约 8：修复前累计量校验（listBySalesOrderCode）与落库
 * 不在同一临界区，两线程都看到「已履约 0」双双通过 → 累计 16 超订单量。
 */
@ExtendWith(MockitoExtension::class)
class FulfillmentOrderConcurrencyTest {

    @Mock private lateinit var salesOrderService: SalesOrderService
    @Mock private lateinit var inventoryFeignClient: InventoryFeignClient
    @Mock private lateinit var packageService: PackageService

    private lateinit var repository: InMemoryFulfillmentOrderRepository
    private lateinit var service: FulfillmentOrderService

    @BeforeEach
    fun setUp() {
        repository = InMemoryFulfillmentOrderRepository()
        service = FulfillmentOrderService(repository, salesOrderService, inventoryFeignClient, packageService)

        val so = SalesOrder().apply {
            salesOrderCode = "SO-1"
            status = SalesOrderStatus.CONFIRMED
            items = mutableListOf(SalesOrderItem("PSKU-1", "SKU-1", 10, BigDecimal.TEN))
        }
        `when`(salesOrderService.findByCode("SO-1")).thenReturn(so)
        `when`(inventoryFeignClient.getWarehouseByCode("WH-1"))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = "WH-1")))
        `when`(inventoryFeignClient.createOutboundOrder(anyOutboundRequest()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        `when`(packageService.findByFulfillmentCode(anyFulfillmentCode()))
            .thenReturn(emptyList())
    }

    private fun anyOutboundRequest(): CreateOutboundOrderRequest =
        org.mockito.ArgumentMatchers.any(CreateOutboundOrderRequest::class.java) ?: dummyOutboundRequest()

    private fun dummyOutboundRequest() = CreateOutboundOrderRequest(
        outboundOrderCode = "stub", warehouseCode = "stub",
        sourceType = "SALES_ORDER", sourceCode = "stub", items = emptyList()
    )

    private fun anyFulfillmentCode(): String =
        org.mockito.ArgumentMatchers.any(String::class.java) ?: "stub"

    private fun request(code: String, qty: Int) = CreateFulfillmentOrderRequest(
        fulfillmentOrderCode = code,
        salesOrderCode = "SO-1",
        warehouseCode = "WH-1",
        items = listOf(FulfillmentItemRequest("SKU-1", qty))
    )

    @Test
    fun `two concurrent creates against a qty-10 order cannot over-fulfill`() {
        val outcomes = runConcurrently(
            listOf(
                { service.create(request("F-A", 8)) },
                { service.create(request("F-B", 8)) },
            )
        )

        val successes = outcomes.count { it == null }
        val qtyErrors = outcomes.filterIsInstance<BusinessException>()
            .filter { it.code == BusinessException.FULFILLMENT_QTY_EXCEED }

        assertThat(successes).isEqualTo(1)
        assertThat(qtyErrors).hasSize(1)

        val totalFulfilled = repository.listBySalesOrderCode("SO-1")
            .filter { it.status != FulfillmentStatus.CANCELLED }
            .flatMap { it.items }
            .sumOf { it.quantity }
        assertThat(totalFulfilled).isLessThanOrEqualTo(10)
    }

    @Test
    fun `two concurrent creates with the same code yield exactly one fulfillment`() {
        val outcomes = runConcurrently(
            listOf(
                { service.create(request("F-DUP", 5)) },
                { service.create(request("F-DUP", 5)) },
            )
        )

        val successes = outcomes.count { it == null }
        val duplicateErrors = outcomes.filterIsInstance<BusinessException>()
            .filter { it.code == BusinessException.FULFILLMENT_CODE_DUPLICATE }

        assertThat(successes).isEqualTo(1)
        assertThat(duplicateErrors).hasSize(1)
        assertThat(repository.findAll()).hasSize(1)
    }
}
