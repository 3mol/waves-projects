package cc.miaooo.waves.logistics.service

import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.logistics.entity.Shipment
import cc.miaooo.waves.logistics.repository.InMemoryShipmentRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest

@ExtendWith(MockitoExtension::class)
class ShipmentServiceTest {

    @Mock private lateinit var logisticsChannelService: LogisticsChannelService
    @Mock private lateinit var freightCalculationService: FreightCalculationService
    @Mock private lateinit var eventPublisher: EventPublisher

    private lateinit var shipmentRepository: InMemoryShipmentRepository
    private lateinit var service: ShipmentService

    @BeforeEach
    fun setUp() {
        shipmentRepository = InMemoryShipmentRepository()
        service = ShipmentService(
            shipmentRepository,
            logisticsChannelService,
            freightCalculationService,
            eventPublisher,
        )
    }

    private fun saveShipment(code: String, status: ShipmentStatus): Shipment {
        return shipmentRepository.save(
            Shipment().apply {
                shipmentCode = code
                packageCode = "PKG-$code"
                channelCode = "CH-1"
                trackingNo = "TRK-$code"
                this.status = status
            }
        )
    }

    @Test
    fun `stats counts shipments by status and list supports multi-status filtering`() {
        saveShipment("SHP-1", ShipmentStatus.CREATED)
        saveShipment("SHP-2", ShipmentStatus.PICKED_UP)
        saveShipment("SHP-3", ShipmentStatus.IN_TRANSIT)
        saveShipment("SHP-4", ShipmentStatus.COMPLETED)
        saveShipment("SHP-5", ShipmentStatus.EXCEPTION)

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(5)
        assertThat(stats.byStatus[ShipmentStatus.CREATED.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.PICKED_UP.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.IN_TRANSIT.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.COMPLETED.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.EXCEPTION.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.DELIVERED.name]).isEqualTo(0)

        val multi = service.list(
            PageRequest.of(0, 10),
            listOf(ShipmentStatus.PICKED_UP, ShipmentStatus.IN_TRANSIT),
        )
        assertThat(multi.total).isEqualTo(2)
        assertThat(multi.content.map { it.shipmentCode })
            .containsExactlyInAnyOrder("SHP-2", "SHP-3")

        val empty = service.list(PageRequest.of(0, 10), emptyList())
        assertThat(empty.total).isEqualTo(5)
    }
}
