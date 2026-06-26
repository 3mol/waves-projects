package cc.miaooo.waves.logistics.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.logistics.entity.Shipment

interface ShipmentRepository : Repository<Shipment, Long> {

    fun findByCode(code: String): Shipment?

    fun existsByCode(code: String): Boolean

    fun existsByPackageCode(packageCode: String): Boolean

    fun listByPackageCode(packageCode: String): List<Shipment>
}
