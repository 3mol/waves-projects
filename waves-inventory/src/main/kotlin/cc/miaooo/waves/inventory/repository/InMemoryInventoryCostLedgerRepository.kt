package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.InventoryCostLedger
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryInventoryCostLedgerRepository :
    InMemoryRepository<InventoryCostLedger>(),
    InventoryCostLedgerRepository {

    override fun findByIdempotencyKey(idempotencyKey: String): InventoryCostLedger? =
        store.values.find { it.idempotencyKey == idempotencyKey }

    override fun findByLedgerCode(ledgerCode: String): InventoryCostLedger? =
        store.values.find { it.ledgerCode == ledgerCode }

    override fun findByWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc(
        warehouseCode: String,
        skuCode: String,
    ): List<InventoryCostLedger> =
        store.values
            .filter { it.warehouseCode == warehouseCode && it.skuCode == skuCode }
            .sortedBy { it.ledgerSeq }

    override fun findByReversalOfLedgerId(reversalOfLedgerId: Long): InventoryCostLedger? =
        store.values.find { it.reversalOfLedgerId == reversalOfLedgerId }

    override fun findBySourceDocCodeAndWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc(
        sourceDocCode: String,
        warehouseCode: String,
        skuCode: String,
    ): List<InventoryCostLedger> =
        store.values
            .filter { it.sourceDocCode == sourceDocCode && it.warehouseCode == warehouseCode && it.skuCode == skuCode }
            .sortedBy { it.ledgerSeq }

    override fun findByWarehouseCodeAndSkuCodeAndLedgerSeqGreaterThanOrderByLedgerSeqAsc(
        warehouseCode: String,
        skuCode: String,
        afterSeq: Long,
    ): List<InventoryCostLedger> =
        store.values
            .filter { it.warehouseCode == warehouseCode && it.skuCode == skuCode && it.ledgerSeq > afterSeq }
            .sortedBy { it.ledgerSeq }

    override fun findDistinctPeriodKeysBefore(periodKey: String): Set<String> =
        store.values
            .map { it.periodKey }
            .filter { it < periodKey }
            .toSet()

    override fun search(
        warehouseCode: String?,
        skuCode: String?,
        periodKey: String?,
        sourceDocCode: String?,
        pageable: Pageable,
    ): Page<InventoryCostLedger> {
        val wh = warehouseCode?.trim()?.takeIf { it.isNotEmpty() }
        val sku = skuCode?.trim()?.takeIf { it.isNotEmpty() }
        val period = periodKey?.trim()?.takeIf { it.isNotEmpty() }
        val doc = sourceDocCode?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { wh == null || it.warehouseCode == wh }
            .filter { sku == null || it.skuCode == sku }
            .filter { period == null || it.periodKey == period }
            .filter { doc == null || it.sourceDocCode == doc }
            .sortedWith(compareByDescending<InventoryCostLedger> { it.occurredAt }.thenByDescending { it.id ?: 0L })
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        return PageImpl(if (from >= to) emptyList() else matched.subList(from, to), pageable, matched.size.toLong())
    }
}
