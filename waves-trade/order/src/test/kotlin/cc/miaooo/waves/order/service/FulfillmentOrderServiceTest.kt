package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.common.enum.PackageStatus
import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.OutboundOrderItemDto
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import cc.miaooo.waves.order.dto.CreateFulfillmentOrderRequest
import cc.miaooo.waves.order.dto.FulfillmentItemRequest
import cc.miaooo.waves.order.entity.FulfillmentItem
import cc.miaooo.waves.order.entity.FulfillmentOrder
import cc.miaooo.waves.order.entity.Package
import cc.miaooo.waves.order.entity.SalesOrder
import cc.miaooo.waves.order.entity.SalesOrderItem
import cc.miaooo.waves.order.repository.InMemoryFulfillmentOrderRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal

@ExtendWith(MockitoExtension::class)
class FulfillmentOrderServiceTest {

    @Mock private lateinit var salesOrderService: SalesOrderService
    @Mock private lateinit var inventoryFeignClient: InventoryFeignClient
    @Mock private lateinit var packageService: PackageService

    private lateinit var fulfillmentOrderRepository: InMemoryFulfillmentOrderRepository
    private lateinit var service: FulfillmentOrderService

    @BeforeEach
    fun setUp() {
        fulfillmentOrderRepository = InMemoryFulfillmentOrderRepository()
        service = FulfillmentOrderService(
            fulfillmentOrderRepository, salesOrderService, inventoryFeignClient, packageService
        )
    }

    private fun saveFulfillment(status: FulfillmentStatus): FulfillmentOrder {
        val f = FulfillmentOrder().apply {
            fulfillmentOrderCode = "F-1"
            salesOrderCode = "SO-1"
            warehouseCode = "WH-1"
            outboundOrderCode = "OB-F-1"
            this.status = status
        }
        return fulfillmentOrderRepository.save(f)
    }

    private fun packageOf(code: String, status: PackageStatus): Package =
        Package().apply {
            packageCode = code
            fulfillmentOrderCode = "F-1"
            this.status = status
        }

    @Test
    fun `cancel cascades to both CREATED and PACKED packages but not HANDED_OVER`() {
        saveFulfillment(FulfillmentStatus.PICKING)
        `when`(packageService.findByFulfillmentCode("F-1")).thenReturn(
            listOf(
                packageOf("PKG-1", PackageStatus.CREATED),
                packageOf("PKG-2", PackageStatus.PACKED),
                packageOf("PKG-3", PackageStatus.HANDED_OVER),
            )
        )
        `when`(inventoryFeignClient.cancelOutboundOrder("OB-F-1"))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))

        service.cancel("F-1")

        assertThat(fulfillmentOrderRepository.findByCode("F-1")!!.status)
            .isEqualTo(FulfillmentStatus.CANCELLED)
        verify(packageService).cancelInternal("PKG-1")
        verify(packageService).cancelInternal("PKG-2")
        verify(packageService, never()).cancelInternal("PKG-3")
        verify(inventoryFeignClient).cancelOutboundOrder("OB-F-1")
        verify(salesOrderService).refreshStatus("SO-1")
    }

    // —— #12 创建链路：孤儿锁补偿与 OB_CODE_DUPLICATE 幂等 ——

    private class SaveFailingFulfillmentRepository : InMemoryFulfillmentOrderRepository() {
        override fun save(entity: FulfillmentOrder): FulfillmentOrder =
            throw IllegalStateException("模拟本地落库失败")
    }

    private fun createRequest(code: String) = CreateFulfillmentOrderRequest(
        fulfillmentOrderCode = code,
        salesOrderCode = "SO-1",
        warehouseCode = "WH-1",
        items = listOf(FulfillmentItemRequest("SKU-1", 5))
    )

    private fun stubCreateBasics(soStatus: SalesOrderStatus = SalesOrderStatus.CONFIRMED) {
        val so = SalesOrder().apply {
            salesOrderCode = "SO-1"
            status = soStatus
            items = mutableListOf(SalesOrderItem("PSKU-1", "SKU-1", 5, BigDecimal.TEN))
        }
        `when`(salesOrderService.findByCode("SO-1")).thenReturn(so)
        `when`(inventoryFeignClient.getWarehouseByCode("WH-1"))
            .thenReturn(ResponseDto.success(WarehouseClientResponse(code = "WH-1")))
    }

    @Test
    fun `save failure after locking triggers compensating cancel of the outbound order`() {
        service = FulfillmentOrderService(
            SaveFailingFulfillmentRepository(), salesOrderService, inventoryFeignClient, packageService
        )
        stubCreateBasics()
        `when`(inventoryFeignClient.createOutboundOrder(anyOutboundRequest()))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        `when`(inventoryFeignClient.cancelOutboundOrder("OB-F-2"))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))

        assertThrows(IllegalStateException::class.java) { service.create(createRequest("F-2")) }

        // 锁已被补偿释放，无孤儿锁；履约单也未落库
        verify(inventoryFeignClient).cancelOutboundOrder("OB-F-2")
    }

    @Test
    fun `OB_CODE_DUPLICATE with a PROCESSING order holding the same lock is reused idempotently`() {
        stubCreateBasics()
        `when`(packageService.findByFulfillmentCode("F-2")).thenReturn(emptyList())
        `when`(inventoryFeignClient.createOutboundOrder(anyOutboundRequest()))
            .thenReturn(ResponseDto.error(5010, "出库单编码已存在"))
        `when`(inventoryFeignClient.getOutboundOrderByCode("OB-F-2"))
            .thenReturn(
                ResponseDto.success(
                    OutboundOrderClientResponse(
                        outboundOrderCode = "OB-F-2",
                        status = "PROCESSING",
                        items = listOf(OutboundOrderItemDto("SKU-1", 5))
                    )
                )
            )

        val response = service.create(createRequest("F-2"))

        // 不再被 OB_CODE_DUPLICATE 卡死：视为锁已存在，续走创建流程
        assertThat(fulfillmentOrderRepository.findByCode("F-2")).isNotNull
        assertThat(response.outboundOrderCode).isEqualTo("OB-F-2")
        verify(inventoryFeignClient, times(1)).createOutboundOrder(anyOutboundRequest())
        verify(inventoryFeignClient, never()).cancelOutboundOrder("OB-F-2")
    }

    @Test
    fun `OB_CODE_DUPLICATE with a CANCELLED prior order re-locks under a suffixed code`() {
        stubCreateBasics()
        `when`(packageService.findByFulfillmentCode("F-2")).thenReturn(emptyList())
        // 第一次（默认码）撞 DUPLICATE，第二次（后缀码 -R1）成功
        `when`(inventoryFeignClient.createOutboundOrder(anyOutboundRequest()))
            .thenReturn(ResponseDto.error(5010, "出库单编码已存在"))
            .thenReturn(ResponseDto.success(OutboundOrderClientResponse()))
        `when`(inventoryFeignClient.getOutboundOrderByCode("OB-F-2"))
            .thenReturn(
                ResponseDto.success(
                    OutboundOrderClientResponse(
                        outboundOrderCode = "OB-F-2",
                        status = "CANCELLED",
                        items = listOf(OutboundOrderItemDto("SKU-1", 5))
                    )
                )
            )

        val response = service.create(createRequest("F-2"))

        // 前次补偿已取消默认码出库单（锁已释放）→ 换 -R1 后缀码重新锁定
        assertThat(response.outboundOrderCode).isEqualTo("OB-F-2-R1")
        assertThat(fulfillmentOrderRepository.findByCode("F-2")!!.outboundOrderCode)
            .isEqualTo("OB-F-2-R1")
        verify(inventoryFeignClient, times(2)).createOutboundOrder(anyOutboundRequest())
    }

    @Test
    fun `inventory upstream business error on create outbound propagates its real code`() {
        stubCreateBasics()
        `when`(inventoryFeignClient.createOutboundOrder(anyOutboundRequest()))
            .thenReturn(ResponseDto.error(5004, "可用库存不足"))

        val ex = assertThrows(BusinessException::class.java) { service.create(createRequest("F-ERR")) }

        assertThat(ex.code).isEqualTo(5004)
        assertThat(ex.message).isEqualTo("可用库存不足")
    }

    @Test
    fun `stats counts fulfillment orders by status and list supports multi-status filtering`() {
        listOf(
            "F-S1" to cc.miaooo.waves.common.enum.FulfillmentStatus.PENDING,
            "F-S2" to cc.miaooo.waves.common.enum.FulfillmentStatus.PICKING,
            "F-S3" to cc.miaooo.waves.common.enum.FulfillmentStatus.SHIPPED,
            "F-S4" to cc.miaooo.waves.common.enum.FulfillmentStatus.CANCELLED,
        ).forEach { (code, status) ->
            fulfillmentOrderRepository.save(
                FulfillmentOrder().apply {
                    fulfillmentOrderCode = code
                    salesOrderCode = "SO-1"
                    warehouseCode = "WH-1"
                    outboundOrderCode = "OB-$code"
                    this.status = status
                }
            )
        }

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(4)
        assertThat(stats.byStatus[cc.miaooo.waves.common.enum.FulfillmentStatus.PENDING.name]).isEqualTo(1)
        assertThat(stats.byStatus[cc.miaooo.waves.common.enum.FulfillmentStatus.PICKING.name]).isEqualTo(1)
        assertThat(stats.byStatus[cc.miaooo.waves.common.enum.FulfillmentStatus.SHIPPED.name]).isEqualTo(1)
        assertThat(stats.byStatus[cc.miaooo.waves.common.enum.FulfillmentStatus.CANCELLED.name]).isEqualTo(1)
        assertThat(stats.byStatus[cc.miaooo.waves.common.enum.FulfillmentStatus.PACKED.name]).isEqualTo(0)

        val multi = service.list(
            org.springframework.data.domain.PageRequest.of(0, 10),
            listOf(
                cc.miaooo.waves.common.enum.FulfillmentStatus.PENDING,
                cc.miaooo.waves.common.enum.FulfillmentStatus.CANCELLED,
            ),
        )
        assertThat(multi.total).isEqualTo(2)
        assertThat(multi.content.map { it.fulfillmentOrderCode })
            .containsExactlyInAnyOrder("F-S1", "F-S4")

        val empty = service.list(org.springframework.data.domain.PageRequest.of(0, 10), emptyList())
        assertThat(empty.total).isEqualTo(4)
    }

    private fun anyOutboundRequest(): CreateOutboundOrderRequest =
        org.mockito.ArgumentMatchers.any(CreateOutboundOrderRequest::class.java) ?: dummyOutboundRequest()

    private fun dummyOutboundRequest() = CreateOutboundOrderRequest(
        outboundOrderCode = "stub", warehouseCode = "stub",
        sourceType = "SALES_ORDER", sourceCode = "stub", items = emptyList()
    )
}
