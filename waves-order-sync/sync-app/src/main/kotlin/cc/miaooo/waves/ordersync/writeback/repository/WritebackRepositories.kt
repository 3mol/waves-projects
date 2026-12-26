package cc.miaooo.waves.ordersync.writeback.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.ordersync.writeback.WritebackStatus
import cc.miaooo.waves.ordersync.writeback.entity.FulfillmentWritebackRecord
import cc.miaooo.waves.ordersync.writeback.entity.OrderCancelWritebackRecord
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface FulfillmentWritebackRecordRepository : Repository<FulfillmentWritebackRecord, Long> {
    fun findByPackageCode(packageCode: String): FulfillmentWritebackRecord?
    fun search(
        shopCode: String?,
        status: WritebackStatus?,
        packageCode: String?,
        salesOrderCode: String?,
        pageable: Pageable,
    ): Page<FulfillmentWritebackRecord>
}

interface OrderCancelWritebackRecordRepository : Repository<OrderCancelWritebackRecord, Long> {
    fun findBySalesOrderCode(salesOrderCode: String): OrderCancelWritebackRecord?
    fun search(
        shopCode: String?,
        status: WritebackStatus?,
        salesOrderCode: String?,
        pageable: Pageable,
    ): Page<OrderCancelWritebackRecord>
}
