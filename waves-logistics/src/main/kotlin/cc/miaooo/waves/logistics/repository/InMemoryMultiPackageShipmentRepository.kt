package cc.miaooo.waves.logistics.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.logistics.entity.MultiPackageShipment
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryMultiPackageShipmentRepository : InMemoryRepository<MultiPackageShipment>(), MultiPackageShipmentRepository {

    override fun findByCode(code: String): MultiPackageShipment? =
        store.values.find { it.shipmentCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.shipmentCode == code }

    override fun existsAnyBoxCode(boxCodes: Set<String>): Boolean =
        store.values.flatMap { it.boxes }.any { it.boxCode in boxCodes }
}
