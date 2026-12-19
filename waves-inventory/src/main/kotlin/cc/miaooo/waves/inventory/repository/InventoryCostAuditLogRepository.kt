package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.inventory.entity.InventoryCostAuditLog
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface InventoryCostAuditLogRepository {
    fun save(entity: InventoryCostAuditLog): InventoryCostAuditLog
    fun findByAuditCode(auditCode: String): InventoryCostAuditLog?
    fun findLatestByWarehouseAndSku(warehouseCode: String, skuCode: String): InventoryCostAuditLog?
    fun findByWarehouseAndSkuOrderByIdAsc(warehouseCode: String, skuCode: String): List<InventoryCostAuditLog>
    fun search(
        warehouseCode: String?,
        skuCode: String?,
        actionType: String?,
        pageable: Pageable,
    ): Page<InventoryCostAuditLog>
}
