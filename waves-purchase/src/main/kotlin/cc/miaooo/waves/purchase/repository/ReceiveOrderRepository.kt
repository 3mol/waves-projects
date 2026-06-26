package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.purchase.entity.ReceiveOrder

interface ReceiveOrderRepository : Repository<ReceiveOrder, Long> {

    fun findByCode(code: String): ReceiveOrder?

    fun existsByCode(code: String): Boolean
}
