package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.purchase.entity.PurchaseOrder
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface PurchaseOrderRepository : Repository<PurchaseOrder, Long> {

    fun findByCode(code: String): PurchaseOrder?

    fun existsByCode(code: String): Boolean

    fun findByStatusIn(statuses: List<PurchaseOrderStatus>, pageable: Pageable): Page<PurchaseOrder>

    fun countByStatus(status: PurchaseOrderStatus): Long
}
