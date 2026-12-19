package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.purchase.entity.PurchaseCostCharge
import cc.miaooo.waves.purchase.enum.PurchaseCostChargeStatus
import cc.miaooo.waves.purchase.repository.PagedInMemorySupport.pageOf
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryPurchaseCostChargeRepository : InMemoryRepository<PurchaseCostCharge>(), PurchaseCostChargeRepository {

    override fun findByCode(code: String): PurchaseCostCharge? =
        store.values.find { it.chargeCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.chargeCode == code }

    override fun search(
        purchaseOrderCode: String?,
        status: PurchaseCostChargeStatus?,
        pageable: Pageable,
    ): Page<PurchaseCostCharge> = pageOf(
        store.values
            .filter { purchaseOrderCode == null || it.purchaseOrderCode == purchaseOrderCode }
            .filter { status == null || it.status == status }
            .sortedByDescending { it.id },
        pageable,
    )

    override fun countByStatus(status: PurchaseCostChargeStatus): Long =
        store.values.count { it.status == status }.toLong()
}
