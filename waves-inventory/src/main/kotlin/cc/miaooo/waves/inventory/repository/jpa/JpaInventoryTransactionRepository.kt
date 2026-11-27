package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.InventoryTransaction
import cc.miaooo.waves.inventory.repository.InventoryTransactionRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaInventoryTransactionRepositoryInner : JpaRepository<InventoryTransaction, Long> {

    // 两个参数都可为 null（"全部"语义），用 COALESCE 跳过 NULL 比较
    @Query(
        """
        SELECT t FROM InventoryTransaction t
        WHERE (:warehouseCode IS NULL OR t.warehouseCode = :warehouseCode)
          AND (:skuCode IS NULL OR t.skuCode = :skuCode)
        ORDER BY t.id DESC
        """,
    )
    fun search(
        @Param("warehouseCode") warehouseCode: String?,
        @Param("skuCode") skuCode: String?,
    ): List<InventoryTransaction>

    fun findAllByOrderByIdDesc(pageable: Pageable): Page<InventoryTransaction>

    fun findByWarehouseCodeOrderByIdDesc(warehouseCode: String, pageable: Pageable): Page<InventoryTransaction>

    fun findBySkuCodeOrderByIdDesc(skuCode: String, pageable: Pageable): Page<InventoryTransaction>

    fun findByWarehouseCodeAndSkuCodeOrderByIdDesc(
        warehouseCode: String,
        skuCode: String,
        pageable: Pageable,
    ): Page<InventoryTransaction>
}

@Repository
@Profile("db")
class JpaInventoryTransactionRepositoryAdapter(
    private val inner: JpaInventoryTransactionRepositoryInner,
) : InventoryTransactionRepository {

    override fun save(tx: InventoryTransaction): InventoryTransaction = inner.save(tx)

    override fun listByWarehouseAndSku(
        warehouseCode: String?,
        skuCode: String?,
    ): List<InventoryTransaction> = inner.search(warehouseCode, skuCode)

    override fun findByWarehouseAndSku(
        warehouseCode: String?,
        skuCode: String?,
        pageable: Pageable,
    ): Page<InventoryTransaction> {
        val wh = warehouseCode?.takeIf { it.isNotBlank() }
        val sku = skuCode?.takeIf { it.isNotBlank() }
        return when {
            wh != null && sku != null -> inner.findByWarehouseCodeAndSkuCodeOrderByIdDesc(wh, sku, pageable)
            wh != null -> inner.findByWarehouseCodeOrderByIdDesc(wh, pageable)
            sku != null -> inner.findBySkuCodeOrderByIdDesc(sku, pageable)
            else -> inner.findAllByOrderByIdDesc(pageable)
        }
    }

    override fun findAll(pageable: Pageable): Page<InventoryTransaction> =
        inner.findAllByOrderByIdDesc(pageable)
}
