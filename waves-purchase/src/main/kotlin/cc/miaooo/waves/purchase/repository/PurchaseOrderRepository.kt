package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.purchase.entity.PurchaseOrder

interface PurchaseOrderRepository : Repository<PurchaseOrder, Long> {

    fun findByCode(code: String): PurchaseOrder?

    fun existsByCode(code: String): Boolean
}
