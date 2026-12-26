package cc.miaooo.waves.order.repository

import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.order.entity.SalesOrder
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface SalesOrderRepository : Repository<SalesOrder, Long> {

    fun findByCode(code: String): SalesOrder?

    fun existsByCode(code: String): Boolean

    /**
     * 原子创建（putIfAbsent 语义，#23）：
     * - 编码未被占用 → 落库并返回入参实体（同一实例）；
     * - 编码已存在 → 返回已存在的实体（≠入参实例，调用方据此判定冲突）。
     *
     * in-memory 实现以仓储级互斥保证「按编码查 + 插入」为临界区；
     * db 实现依赖 sales_order_code 唯一约束，并发撞约束时抛
     * BusinessException(SALES_ORDER_CODE_DUPLICATE)。
     */
    fun findByStatusIn(statuses: List<SalesOrderStatus>, pageable: Pageable): Page<SalesOrder>

    fun findByFilter(
        shopCode: String?,
        statuses: List<SalesOrderStatus>?,
        pageable: Pageable,
    ): Page<SalesOrder>

    fun countByStatus(status: SalesOrderStatus): Long

    fun findByShopCodeAndStatus(shopCode: String, status: SalesOrderStatus): List<SalesOrder>

    fun saveIfAbsent(entity: SalesOrder): SalesOrder
}
