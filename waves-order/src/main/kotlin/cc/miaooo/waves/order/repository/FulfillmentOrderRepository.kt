package cc.miaooo.waves.order.repository

import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.order.entity.FulfillmentOrder
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface FulfillmentOrderRepository : Repository<FulfillmentOrder, Long> {

    fun findByCode(code: String): FulfillmentOrder?

    fun existsByCode(code: String): Boolean

    fun listBySalesOrderCode(salesOrderCode: String): List<FulfillmentOrder>

    fun findByStatusIn(statuses: List<FulfillmentStatus>, pageable: Pageable): Page<FulfillmentOrder>

    fun countByStatus(status: FulfillmentStatus): Long

    /**
     * 原子创建（putIfAbsent 语义，#23）：
     * - 编码未被占用 → 落库并返回入参实体（同一实例）；
     * - 编码已存在 → 返回已存在的实体（≠入参实例，调用方据此判定冲突）。
     *
     * in-memory 实现以仓储级互斥保证「按编码查 + 插入」为临界区；
     * db 实现依赖 fulfillment_order_code 唯一约束，并发撞约束时抛
     * BusinessException(FULFILLMENT_CODE_DUPLICATE)。
     */
    fun saveIfAbsent(entity: FulfillmentOrder): FulfillmentOrder
}
