package cc.miaooo.waves.logistics.repository

import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.logistics.entity.MultiPackageShipment
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface MultiPackageShipmentRepository : Repository<MultiPackageShipment, Long> {

    fun findByCode(code: String): MultiPackageShipment?

    fun existsByCode(code: String): Boolean

    fun existsAnyBoxCode(boxCodes: Set<String>): Boolean

    fun findByStatusIn(statuses: List<ShipmentStatus>, pageable: Pageable): Page<MultiPackageShipment>

    fun countByStatus(status: ShipmentStatus): Long
}
