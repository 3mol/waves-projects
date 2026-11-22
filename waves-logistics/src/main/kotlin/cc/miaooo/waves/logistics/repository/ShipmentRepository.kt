package cc.miaooo.waves.logistics.repository

import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.logistics.entity.Shipment
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface ShipmentRepository : Repository<Shipment, Long> {

    fun findByCode(code: String): Shipment?

    fun existsByCode(code: String): Boolean

    fun existsByPackageCode(packageCode: String): Boolean

    fun listByPackageCode(packageCode: String): List<Shipment>

    fun findByStatusIn(statuses: List<ShipmentStatus>, pageable: Pageable): Page<Shipment>

    fun countByStatus(status: ShipmentStatus): Long
}
