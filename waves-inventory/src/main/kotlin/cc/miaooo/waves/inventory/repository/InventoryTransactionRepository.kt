package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.inventory.entity.InventoryTransaction
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

/**
 * 库存流水仓储。流水只追加（不可变），用于审计与查询。
 */
interface InventoryTransactionRepository {

    fun save(tx: InventoryTransaction): InventoryTransaction

    fun listByWarehouseAndSku(warehouseCode: String?, skuCode: String?): List<InventoryTransaction>

    fun findByWarehouseAndSku(
        warehouseCode: String?,
        skuCode: String?,
        pageable: Pageable,
    ): Page<InventoryTransaction>

    fun findAll(pageable: Pageable): Page<InventoryTransaction>
}
