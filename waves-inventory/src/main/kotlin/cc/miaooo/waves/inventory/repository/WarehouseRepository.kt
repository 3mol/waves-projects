package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.Warehouse

interface WarehouseRepository : Repository<Warehouse, Long> {

    fun findByCode(code: String): Warehouse?

    fun existsByCode(code: String): Boolean
}
