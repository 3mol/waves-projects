package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.purchase.entity.PurchaseReturn

interface PurchaseReturnRepository : Repository<PurchaseReturn, Long> {

    fun findByCode(code: String): PurchaseReturn?

    fun existsByCode(code: String): Boolean
}
