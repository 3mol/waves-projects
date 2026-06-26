package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.purchase.entity.Supplier

interface SupplierRepository : Repository<Supplier, Long> {

    fun findByCode(code: String): Supplier?

    fun existsByCode(code: String): Boolean
}
