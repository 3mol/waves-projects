package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.purchase.entity.PurchaseReturn
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryPurchaseReturnRepository : InMemoryRepository<PurchaseReturn>(), PurchaseReturnRepository {

    override fun findByCode(code: String): PurchaseReturn? =
        store.values.find { it.returnCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.returnCode == code }
}
