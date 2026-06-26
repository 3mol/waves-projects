package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.purchase.entity.Supplier
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemorySupplierRepository : InMemoryRepository<Supplier>(), SupplierRepository {

    override fun findByCode(code: String): Supplier? =
        store.values.find { it.code == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.code == code }
}
