package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.purchase.entity.PurchaseOrder
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryPurchaseOrderRepository : InMemoryRepository<PurchaseOrder>(), PurchaseOrderRepository {

    override fun findByCode(code: String): PurchaseOrder? =
        store.values.find { it.purchaseOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.purchaseOrderCode == code }
}
