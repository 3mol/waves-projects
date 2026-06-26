package cc.miaooo.waves.logistics.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.logistics.entity.Shipment
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryShipmentRepository : InMemoryRepository<Shipment>(), ShipmentRepository {

    override fun findByCode(code: String): Shipment? =
        store.values.find { it.shipmentCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.shipmentCode == code }

    override fun existsByPackageCode(packageCode: String): Boolean =
        store.values.any { it.packageCode == packageCode }

    override fun listByPackageCode(packageCode: String): List<Shipment> =
        store.values.filter { it.packageCode == packageCode }.toList()
}
