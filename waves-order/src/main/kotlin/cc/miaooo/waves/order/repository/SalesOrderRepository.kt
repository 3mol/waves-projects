package cc.miaooo.waves.order.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.order.entity.SalesOrder

interface SalesOrderRepository : Repository<SalesOrder, Long> {

    fun findByCode(code: String): SalesOrder?

    fun existsByCode(code: String): Boolean
}
