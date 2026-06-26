package cc.miaooo.waves.logistics.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.logistics.entity.MultiPackageShipment

interface MultiPackageShipmentRepository : Repository<MultiPackageShipment, Long> {

    fun findByCode(code: String): MultiPackageShipment?

    fun existsByCode(code: String): Boolean

    fun existsAnyBoxCode(boxCodes: Set<String>): Boolean
}
