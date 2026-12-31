package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.purchase.entity.PurchasePriceAdjustment
import cc.miaooo.waves.purchase.enum.PurchasePriceAdjustmentStatus
import cc.miaooo.waves.purchase.repository.PagedInMemorySupport.pageOf
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryPurchasePriceAdjustmentRepository : InMemoryRepository<PurchasePriceAdjustment>(), PurchasePriceAdjustmentRepository {

    override fun findByCode(code: String): PurchasePriceAdjustment? =
        store.values.find { it.adjustmentCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.adjustmentCode == code }

    override fun search(
        purchaseOrderCode: String?,
        receiveOrderCode: String?,
        status: PurchasePriceAdjustmentStatus?,
        pageable: Pageable,
    ): Page<PurchasePriceAdjustment> = pageOf(
        store.values
            .filter { purchaseOrderCode == null || it.purchaseOrderCode == purchaseOrderCode }
            .filter { receiveOrderCode == null || it.receiveOrderCode == receiveOrderCode }
            .filter { status == null || it.status == status }
            .sortedByDescending { it.id },
        pageable,
    )

    override fun countByStatus(status: PurchasePriceAdjustmentStatus): Long =
        store.values.count { it.status == status }.toLong()
}
