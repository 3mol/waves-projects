package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.common.enum.PackageStatus
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.order.entity.FulfillmentOrder
import cc.miaooo.waves.order.entity.Package
import cc.miaooo.waves.order.repository.InMemoryFulfillmentOrderRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension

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
            .thenReturn(cc.miaooo.waves.common.dto.ResponseDto())

        service.cancel("F-1")

        assertThat(fulfillmentOrderRepository.findByCode("F-1")!!.status)
            .isEqualTo(FulfillmentStatus.CANCELLED)
        verify(packageService).cancelInternal("PKG-1")
        verify(packageService).cancelInternal("PKG-2")
        verify(packageService, never()).cancelInternal("PKG-3")
        verify(inventoryFeignClient).cancelOutboundOrder("OB-F-1")
        verify(salesOrderService).refreshStatus("SO-1")
    }
}
