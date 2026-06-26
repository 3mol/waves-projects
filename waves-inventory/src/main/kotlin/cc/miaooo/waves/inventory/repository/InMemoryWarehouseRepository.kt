package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.Warehouse
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryWarehouseRepository : InMemoryRepository<Warehouse>(), WarehouseRepository {

    override fun findByCode(code: String): Warehouse? =
        store.values.find { it.code == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.code == code }
}
