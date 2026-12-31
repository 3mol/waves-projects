package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.WarehouseType
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.Warehouse
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface WarehouseRepository : Repository<Warehouse, Long> {

    fun findByCode(code: String): Warehouse?

    fun existsByCode(code: String): Boolean

    fun findByType(type: WarehouseType, pageable: Pageable): Page<Warehouse>

    fun search(
        type: WarehouseType?,
        countryCode: String?,
        regionCode: String?,
        pageable: Pageable,
    ): Page<Warehouse>
}
