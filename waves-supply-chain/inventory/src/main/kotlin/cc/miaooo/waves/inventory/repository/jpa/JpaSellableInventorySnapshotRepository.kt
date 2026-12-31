package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.SellableInventorySnapshot
import cc.miaooo.waves.inventory.repository.SellableInventorySnapshotRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaSellableInventorySnapshotRepositoryInner : JpaRepository<SellableInventorySnapshot, Long> {
    fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): SellableInventorySnapshot?
    fun findBySkuCodeOrderByShopCodeAscPlatformSkuAsc(skuCode: String): List<SellableInventorySnapshot>
    fun findByShopCodeOrderByPlatformSkuAsc(shopCode: String): List<SellableInventorySnapshot>

    @Query("SELECT DISTINCT s.skuCode FROM SellableInventorySnapshot s")
    fun findDistinctSkuCodes(): List<String>

    @Query(
        """
        SELECT s FROM SellableInventorySnapshot s
        WHERE (:shopCode IS NULL OR s.shopCode = :shopCode)
          AND (:skuCode IS NULL OR s.skuCode = :skuCode)
          AND (:platformSku IS NULL OR s.platformSku = :platformSku)
        ORDER BY s.shopCode ASC, s.platformSku ASC
        """,
    )
    fun search(
        @Param("shopCode") shopCode: String?,
        @Param("skuCode") skuCode: String?,
        @Param("platformSku") platformSku: String?,
        pageable: Pageable,
    ): Page<SellableInventorySnapshot>
}

@Repository
@Profile("db")
class JpaSellableInventorySnapshotRepositoryAdapter(
    private val inner: JpaSellableInventorySnapshotRepositoryInner,
) : SellableInventorySnapshotRepository {

    override fun save(entity: SellableInventorySnapshot): SellableInventorySnapshot = inner.save(entity)
    override fun findById(id: Long): SellableInventorySnapshot? = inner.findById(id).orElse(null)
    override fun findAll(): List<SellableInventorySnapshot> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<SellableInventorySnapshot> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): SellableInventorySnapshot? =
        inner.findByShopCodeAndPlatformSku(shopCode, platformSku)

    override fun listBySkuCode(skuCode: String): List<SellableInventorySnapshot> =
        inner.findBySkuCodeOrderByShopCodeAscPlatformSkuAsc(skuCode)

    override fun listByShopCode(shopCode: String): List<SellableInventorySnapshot> =
        inner.findByShopCodeOrderByPlatformSkuAsc(shopCode)

    override fun search(
        shopCode: String?,
        skuCode: String?,
        platformSku: String?,
        pageable: Pageable,
    ): Page<SellableInventorySnapshot> = inner.search(
        shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
        skuCode?.trim()?.takeIf { it.isNotEmpty() },
        platformSku?.trim()?.takeIf { it.isNotEmpty() },
        pageable,
    )

    override fun findDistinctSkuCodes(): Set<String> = inner.findDistinctSkuCodes().toSet()
}
