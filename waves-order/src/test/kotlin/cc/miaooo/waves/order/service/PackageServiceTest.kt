package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.common.enum.PackageStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.client.LogisticsFeignClient
import cc.miaooo.waves.logistics.client.dto.CreateShipmentRequest
import cc.miaooo.waves.logistics.client.dto.ShipmentClientResponse
import cc.miaooo.waves.order.dto.HandoverRequest
import cc.miaooo.waves.order.entity.FulfillmentOrder
import cc.miaooo.waves.order.entity.Package
import cc.miaooo.waves.order.entity.PackageItem
import cc.miaooo.waves.order.repository.InMemoryPackageRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension

@ExtendWith(MockitoExtension::class)
class PackageServiceTest {

    @Mock private lateinit var fulfillmentOrderService: FulfillmentOrderService
    @Mock private lateinit var logisticsFeignClient: LogisticsFeignClient

    private lateinit var packageRepository: InMemoryPackageRepository
    private lateinit var service: PackageService

    @BeforeEach
    fun setUp() {
        packageRepository = InMemoryPackageRepository()
        service = PackageService(packageRepository, fulfillmentOrderService, logisticsFeignClient)
    }

    private fun savePackage(code: String, fulfillmentCode: String, status: PackageStatus): Package {
        val p = Package().apply {
            packageCode = code
            fulfillmentOrderCode = fulfillmentCode
            this.status = status
            items = mutableListOf(PackageItem("SKU-1", 1))
        }
        return packageRepository.save(p)
    }

    private fun stubFulfillment(status: FulfillmentStatus): FulfillmentOrder {
        val f = FulfillmentOrder().apply {
            fulfillmentOrderCode = "F-1"
            salesOrderCode = "SO-1"
            warehouseCode = "WH-1"
            this.status = status
        }
        `when`(fulfillmentOrderService.findByCode("F-1")).thenReturn(f)
        return f
    }

    @Test
    fun `cancelInternal marks CREATED and PACKED packages as CANCELLED but leaves HANDED_OVER untouched`() {
        savePackage("PKG-1", "F-1", PackageStatus.CREATED)
        savePackage("PKG-2", "F-1", PackageStatus.PACKED)
        savePackage("PKG-3", "F-1", PackageStatus.HANDED_OVER)

        listOf("PKG-1", "PKG-2", "PKG-3").forEach { service.cancelInternal(it) }

        assertThat(packageRepository.findByCode("PKG-1")!!.status).isEqualTo(PackageStatus.CANCELLED)
        assertThat(packageRepository.findByCode("PKG-2")!!.status).isEqualTo(PackageStatus.CANCELLED)
        assertThat(packageRepository.findByCode("PKG-3")!!.status).isEqualTo(PackageStatus.HANDED_OVER)
    }

    @Test
    fun `pack is rejected when the owning fulfillment is CANCELLED`() {
        savePackage("PKG-4", "F-1", PackageStatus.CREATED)
        stubFulfillment(FulfillmentStatus.CANCELLED)

        val ex = assertThrows(BusinessException::class.java) { service.pack("PKG-4") }

        assertThat(ex.code).isEqualTo(BusinessException.FULFILLMENT_STATUS_INVALID)
        assertThat(packageRepository.findByCode("PKG-4")!!.status).isEqualTo(PackageStatus.CREATED)
    }

    @Test
    fun `handover is rejected without creating a shipment when the owning fulfillment is CANCELLED`() {
        savePackage("PKG-5", "F-1", PackageStatus.PACKED)
        stubFulfillment(FulfillmentStatus.CANCELLED)

        val ex = assertThrows(BusinessException::class.java) {
            service.handover("PKG-5", HandoverRequest("DHL", "US", "CA-1"))
        }

        assertThat(ex.code).isEqualTo(BusinessException.FULFILLMENT_STATUS_INVALID)
        assertThat(packageRepository.findByCode("PKG-5")!!.status).isEqualTo(PackageStatus.PACKED)
        verifyNoInteractions(logisticsFeignClient)
    }

    @Test
    fun `handover is rejected for a CANCELLED package after cascade cancellation`() {
        savePackage("PKG-6", "F-1", PackageStatus.PACKED)
        service.cancelInternal("PKG-6")

        val ex = assertThrows(BusinessException::class.java) {
            service.handover("PKG-6", HandoverRequest("DHL", "US", "CA-1"))
        }

        assertThat(ex.code).isEqualTo(BusinessException.FULFILLMENT_STATUS_INVALID)
        verifyNoInteractions(logisticsFeignClient)
    }

    @Test
    fun `pack succeeds for a CREATED package under an active fulfillment`() {
        savePackage("PKG-7", "F-1", PackageStatus.CREATED)
        stubFulfillment(FulfillmentStatus.PICKING)

        service.pack("PKG-7")

        assertThat(packageRepository.findByCode("PKG-7")!!.status).isEqualTo(PackageStatus.PACKED)
        verify(fulfillmentOrderService).markPackedIfAllPacked("F-1")
    }

    @Test
    fun `stats counts packages by status and list supports multi-status filtering`() {
        savePackage("PKG-S1", "F-1", PackageStatus.CREATED)
        savePackage("PKG-S2", "F-1", PackageStatus.PACKED)
        savePackage("PKG-S3", "F-1", PackageStatus.HANDED_OVER)
        savePackage("PKG-S4", "F-1", PackageStatus.CANCELLED)

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(4)
        assertThat(stats.byStatus[PackageStatus.CREATED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PackageStatus.PACKED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PackageStatus.HANDED_OVER.name]).isEqualTo(1)
        assertThat(stats.byStatus[PackageStatus.CANCELLED.name]).isEqualTo(1)

        val multi = service.list(
            org.springframework.data.domain.PageRequest.of(0, 10),
            listOf(PackageStatus.PACKED, PackageStatus.HANDED_OVER),
        )
        assertThat(multi.total).isEqualTo(2)
        assertThat(multi.content.map { it.packageCode })
            .containsExactlyInAnyOrder("PKG-S2", "PKG-S3")

        val empty = service.list(org.springframework.data.domain.PageRequest.of(0, 10), emptyList())
        assertThat(empty.total).isEqualTo(4)
    }

    @Test
    fun `handover reuses existing shipment when createShipment reports SHIPMENT_CODE_DUPLICATE`() {
        savePackage("PKG-DUP-1", "F-1", PackageStatus.PACKED)
        stubFulfillment(FulfillmentStatus.PACKED)
        val createReq = CreateShipmentRequest(
            shipmentCode = "SHP-PKG-DUP-1",
            packageCode = "PKG-DUP-1",
            channelCode = "DEMO-CH-EXPRESS",
            destinationCountry = "CN",
            destinationZone = "CN-110000",
        )
        `when`(logisticsFeignClient.createShipment(createReq))
            .thenReturn(ResponseDto.error(BusinessException.SHIPMENT_CODE_DUPLICATE, "运单编码已存在: SHP-PKG-DUP-1"))
        `when`(logisticsFeignClient.listByPackage("PKG-DUP-1"))
            .thenReturn(
                ResponseDto.success(
                    listOf(
                        ShipmentClientResponse(
                            shipmentCode = "SHP-PKG-DUP-1",
                            packageCode = "PKG-DUP-1",
                            channelCode = "DEMO-CH-EXPRESS",
                            status = "COMPLETED",
                        )
                    )
                )
            )

        val resp = service.handover(
            "PKG-DUP-1",
            HandoverRequest("DEMO-CH-EXPRESS", "CN", "CN-110000"),
        )

        assertThat(resp.status).isEqualTo(PackageStatus.HANDED_OVER)
        assertThat(resp.shipmentCode).isEqualTo("SHP-PKG-DUP-1")
        verify(fulfillmentOrderService).markShippedIfAllHandedOver("F-1")
    }
}
