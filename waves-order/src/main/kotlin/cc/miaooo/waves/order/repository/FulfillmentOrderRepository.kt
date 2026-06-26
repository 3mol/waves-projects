package cc.miaooo.waves.order.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.order.entity.FulfillmentOrder

interface FulfillmentOrderRepository : Repository<FulfillmentOrder, Long> {

    fun findByCode(code: String): FulfillmentOrder?

    fun existsByCode(code: String): Boolean

    fun listBySalesOrderCode(salesOrderCode: String): List<FulfillmentOrder>
}
