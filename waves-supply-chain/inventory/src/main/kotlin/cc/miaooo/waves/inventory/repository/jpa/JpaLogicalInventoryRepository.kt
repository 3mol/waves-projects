package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.LogicalInventory
import cc.miaooo.waves.inventory.repository.LogicalInventoryRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaLogicalInventoryRepositoryInner : JpaRepository<LogicalInventory, Long> {
    fun findByShopCodeAndSkuCode(shopCode: String, skuCode: String): LogicalInventory?
    fun findBySkuCodeOrderByShopCodeAsc(skuCode: String): List<LogicalInventory>
    fun findByShopCodeOrderBySkuCodeAsc(shopCode: String): List<LogicalInventory>
    fun deleteByShopCodeAndSkuCode(shopCode: String, skuCode: String): Long

    @Query(
        """
        SELECT l FROM LogicalInventory l
        WHERE (:shopCode IS NULL OR l.shopCode = :shopCode)
          AND (:skuCode IS NULL OR l.skuCode = :skuCode)
          AND (:scopeKey IS NULL OR l.scopeKey = :scopeKey)
        ORDER BY l.skuCode ASC, l.shopCode ASC
        """,
    )
    fun search(
        @Param("shopCode") shopCode: String?,
        @Param("skuCode") skuCode: String?,
        @Param("scopeKey") scopeKey: String?,
        pageable: Pageable,
    ): Page<LogicalInventory>
}

@Repository
@Profile("db")
class JpaLogicalInventoryRepositoryAdapter(
    private val inner: JpaLogicalInventoryRepositoryInner,
) : LogicalInventoryRepository {

    override fun save(entity: LogicalInventory): LogicalInventory = inner.save(entity)
    override fun findById(id: Long): LogicalInventory? = inner.findById(id).orElse(null)
    override fun findAll(): List<LogicalInventory> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<LogicalInventory> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByShopCodeAndSkuCode(shopCode: String, skuCode: String): LogicalInventory? =
        inner.findByShopCodeAndSkuCode(shopCode, skuCode)

    override fun listBySkuCode(skuCode: String): List<LogicalInventory> =
        inner.findBySkuCodeOrderByShopCodeAsc(skuCode)

    override fun listByShopCode(shopCode: String): List<LogicalInventory> =
        inner.findByShopCodeOrderBySkuCodeAsc(shopCode)

    override fun search(
        shopCode: String?,
        skuCode: String?,
        scopeKey: String?,
        pageable: Pageable,
    ): Page<LogicalInventory> = inner.search(
        shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
        skuCode?.trim()?.takeIf { it.isNotEmpty() },
        scopeKey?.trim()?.takeIf { it.isNotEmpty() },
        pageable,
    )

    override fun deleteByShopCodeAndSkuCode(shopCode: String, skuCode: String): Boolean =
        inner.deleteByShopCodeAndSkuCode(shopCode, skuCode) > 0L
}
