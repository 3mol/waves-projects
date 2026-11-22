package cc.miaooo.waves.logistics.service

import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.logistics.entity.MultiPackageShipment
import cc.miaooo.waves.logistics.repository.InMemoryMultiPackageShipmentRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest

@ExtendWith(MockitoExtension::class)
class MultiPackageShipmentServiceTest {

    @Mock private lateinit var logisticsChannelService: LogisticsChannelService
    @Mock private lateinit var freightCalculationService: FreightCalculationService
    @Mock private lateinit var eventPublisher: EventPublisher

    private lateinit var repository: InMemoryMultiPackageShipmentRepository
    private lateinit var service: MultiPackageShipmentService

    @BeforeEach
    fun setUp() {
        repository = InMemoryMultiPackageShipmentRepository()
        service = MultiPackageShipmentService(
            repository,
            logisticsChannelService,
            freightCalculationService,
            eventPublisher,
        )
    }

    private fun saveMps(code: String, status: ShipmentStatus): MultiPackageShipment {
        return repository.save(
            MultiPackageShipment().apply {
                shipmentCode = code
                channelCode = "CH-1"
                trackingNo = "MPS-TRK-$code"
                destinationWarehouseCode = "WH-US"
                this.status = status
            }
        )
    }

    @Test
    fun `stats counts multi-package shipments by status and list supports multi-status filtering`() {
        saveMps("MPS-1", ShipmentStatus.CREATED)
        saveMps("MPS-2", ShipmentStatus.IN_TRANSIT)
        saveMps("MPS-3", ShipmentStatus.COMPLETED)

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(3)
        assertThat(stats.byStatus[ShipmentStatus.CREATED.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.IN_TRANSIT.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.COMPLETED.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.EXCEPTION.name]).isEqualTo(0)

        val multi = service.list(
            PageRequest.of(0, 10),
            listOf(ShipmentStatus.CREATED, ShipmentStatus.COMPLETED),
        )
        assertThat(multi.total).isEqualTo(2)
        assertThat(multi.content.map { it.shipmentCode })
            .containsExactlyInAnyOrder("MPS-1", "MPS-3")

        val empty = service.list(PageRequest.of(0, 10), emptyList())
        assertThat(empty.total).isEqualTo(3)
    }
}
