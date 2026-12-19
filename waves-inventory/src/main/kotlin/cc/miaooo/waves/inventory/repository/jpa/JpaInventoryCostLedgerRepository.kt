package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.InventoryCostLedger
import cc.miaooo.waves.inventory.repository.InventoryCostLedgerRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaInventoryCostLedgerRepositoryInner : JpaRepository<InventoryCostLedger, Long> {
    fun findByIdempotencyKey(idempotencyKey: String): InventoryCostLedger?
    fun findByLedgerCode(ledgerCode: String): InventoryCostLedger?
    fun findByWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc(warehouseCode: String, skuCode: String): List<InventoryCostLedger>
    fun findByReversalOfLedgerId(reversalOfLedgerId: Long): InventoryCostLedger?
    fun findBySourceDocCodeAndWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc(
        sourceDocCode: String,
        warehouseCode: String,
        skuCode: String,
    ): List<InventoryCostLedger>
    fun findByWarehouseCodeAndSkuCodeAndLedgerSeqGreaterThanOrderByLedgerSeqAsc(
        warehouseCode: String,
        skuCode: String,
        afterSeq: Long,
    ): List<InventoryCostLedger>

    @Query("SELECT DISTINCT l.periodKey FROM InventoryCostLedger l WHERE l.periodKey < :periodKey")
    fun findDistinctPeriodKeysBefore(@Param("periodKey") periodKey: String): List<String>

    @Query(
        """
        SELECT l FROM InventoryCostLedger l
        WHERE (:warehouseCode IS NULL OR l.warehouseCode = :warehouseCode)
          AND (:skuCode IS NULL OR l.skuCode = :skuCode)
          AND (:periodKey IS NULL OR l.periodKey = :periodKey)
          AND (:sourceDocCode IS NULL OR l.sourceDocCode = :sourceDocCode)
        ORDER BY l.occurredAt DESC, l.id DESC
        """,
    )
    fun search(
        @Param("warehouseCode") warehouseCode: String?,
        @Param("skuCode") skuCode: String?,
        @Param("periodKey") periodKey: String?,
        @Param("sourceDocCode") sourceDocCode: String?,
        pageable: Pageable,
    ): Page<InventoryCostLedger>
}

@Repository
@Profile("db")
class JpaInventoryCostLedgerRepositoryAdapter(
    private val inner: JpaInventoryCostLedgerRepositoryInner,
) : InventoryCostLedgerRepository {

    override fun save(entity: InventoryCostLedger): InventoryCostLedger = inner.save(entity)
    override fun findById(id: Long): InventoryCostLedger? = inner.findById(id).orElse(null)
    override fun findAll(): List<InventoryCostLedger> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<InventoryCostLedger> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByIdempotencyKey(idempotencyKey: String): InventoryCostLedger? =
        inner.findByIdempotencyKey(idempotencyKey)

    override fun findByLedgerCode(ledgerCode: String): InventoryCostLedger? =
        inner.findByLedgerCode(ledgerCode)

    override fun findByWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc(
        warehouseCode: String,
        skuCode: String,
    ): List<InventoryCostLedger> =
        inner.findByWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc(warehouseCode, skuCode)

    override fun findByReversalOfLedgerId(reversalOfLedgerId: Long): InventoryCostLedger? =
        inner.findByReversalOfLedgerId(reversalOfLedgerId)

    override fun findBySourceDocCodeAndWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc(
        sourceDocCode: String,
        warehouseCode: String,
        skuCode: String,
    ): List<InventoryCostLedger> =
        inner.findBySourceDocCodeAndWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc(sourceDocCode, warehouseCode, skuCode)

    override fun findByWarehouseCodeAndSkuCodeAndLedgerSeqGreaterThanOrderByLedgerSeqAsc(
        warehouseCode: String,
        skuCode: String,
        afterSeq: Long,
    ): List<InventoryCostLedger> =
        inner.findByWarehouseCodeAndSkuCodeAndLedgerSeqGreaterThanOrderByLedgerSeqAsc(warehouseCode, skuCode, afterSeq)

    override fun findDistinctPeriodKeysBefore(periodKey: String): Set<String> =
        inner.findDistinctPeriodKeysBefore(periodKey).toSet()

    override fun search(
        warehouseCode: String?,
        skuCode: String?,
        periodKey: String?,
        sourceDocCode: String?,
        pageable: Pageable,
    ): Page<InventoryCostLedger> = inner.search(
        warehouseCode?.trim()?.takeIf { it.isNotEmpty() },
        skuCode?.trim()?.takeIf { it.isNotEmpty() },
        periodKey?.trim()?.takeIf { it.isNotEmpty() },
        sourceDocCode?.trim()?.takeIf { it.isNotEmpty() },
        pageable,
    )
}
