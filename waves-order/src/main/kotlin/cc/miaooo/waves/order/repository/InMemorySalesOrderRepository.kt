package cc.miaooo.waves.order.repository

import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.order.entity.SalesOrder
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemorySalesOrderRepository : InMemoryRepository<SalesOrder>(), SalesOrderRepository {

    override fun findByCode(code: String): SalesOrder? =
        store.values.find { it.salesOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.salesOrderCode == code }

    /**
     * 「按编码查 + 插入」整体为一个临界区（#23）：existsByCode 后 save 的
     * check-then-act 窗口里，并发同码请求可双双通过检查各自落库。
     * 注意 save 须在锁内调用（虚调用），子类对 save 的覆盖（如测试桩）同样被串行化。
     */
    override fun findByStatusIn(
        statuses: List<SalesOrderStatus>,
        pageable: Pageable,
    ): Page<SalesOrder> = findByFilter(shopCode = null, statuses = statuses, pageable = pageable)

    override fun findByFilter(
        shopCode: String?,
        statuses: List<SalesOrderStatus>?,
        pageable: Pageable,
    ): Page<SalesOrder> {
        if (statuses != null && statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        val normalizedShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { normalizedShop == null || it.shopCode == normalizedShop }
            .filter { statuses == null || it.status in statuses }
            .sortedByDescending { it.id }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    override fun countByStatus(status: SalesOrderStatus): Long =
        store.values.count { it.status == status }.toLong()

    override fun findByShopCodeAndStatus(shopCode: String, status: SalesOrderStatus): List<SalesOrder> {
        val normalizedShop = shopCode.trim().uppercase()
        return store.values.filter { it.shopCode == normalizedShop && it.status == status }
    }

    override fun saveIfAbsent(entity: SalesOrder): SalesOrder = synchronized(store) {
        store.values.find { it.salesOrderCode == entity.salesOrderCode } ?: save(entity)
    }
}
