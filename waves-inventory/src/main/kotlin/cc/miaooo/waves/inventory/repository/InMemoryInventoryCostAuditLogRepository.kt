package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.inventory.entity.InventoryCostAuditLog
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Repository
@Profile("in-memory")
class InMemoryInventoryCostAuditLogRepository : InventoryCostAuditLogRepository {

    private val idSeq = AtomicLong(1)
    private val store = ConcurrentHashMap<Long, InventoryCostAuditLog>()

    override fun save(entity: InventoryCostAuditLog): InventoryCostAuditLog {
        val id = entity.id ?: idSeq.getAndIncrement().also { entity.id = it }
        store[id] = entity
        return entity
    }

    override fun findByAuditCode(auditCode: String): InventoryCostAuditLog? =
        store.values.find { it.auditCode == auditCode }

    override fun findLatestByWarehouseAndSku(warehouseCode: String, skuCode: String): InventoryCostAuditLog? =
        store.values
            .filter { it.warehouseCode == warehouseCode && it.skuCode == skuCode }
            .maxByOrNull { it.id ?: 0L }

    override fun findByWarehouseAndSkuOrderByIdAsc(
        warehouseCode: String,
        skuCode: String,
    ): List<InventoryCostAuditLog> =
        store.values
            .filter { it.warehouseCode == warehouseCode && it.skuCode == skuCode }
            .sortedBy { it.id ?: 0L }

    override fun search(
        warehouseCode: String?,
        skuCode: String?,
        actionType: String?,
        pageable: Pageable,
    ): Page<InventoryCostAuditLog> {
        val wh = warehouseCode?.trim()?.takeIf { it.isNotEmpty() }
        val sku = skuCode?.trim()?.takeIf { it.isNotEmpty() }
        val action = actionType?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { wh == null || it.warehouseCode == wh }
            .filter { sku == null || it.skuCode == sku }
            .filter { action == null || it.actionType == action }
            .sortedByDescending { it.id ?: 0L }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        return PageImpl(if (from >= to) emptyList() else matched.subList(from, to), pageable, matched.size.toLong())
    }
}
