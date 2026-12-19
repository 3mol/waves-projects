package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.InventoryCostLedger
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface InventoryCostLedgerRepository : Repository<InventoryCostLedger, Long> {
    fun findByIdempotencyKey(idempotencyKey: String): InventoryCostLedger?
    fun findByLedgerCode(ledgerCode: String): InventoryCostLedger?
    fun findByWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc(warehouseCode: String, skuCode: String): List<InventoryCostLedger>
    fun search(
        warehouseCode: String?,
        skuCode: String?,
        periodKey: String?,
        sourceDocCode: String?,
        pageable: Pageable,
    ): Page<InventoryCostLedger>
}
