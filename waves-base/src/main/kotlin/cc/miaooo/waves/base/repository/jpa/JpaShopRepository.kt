package cc.miaooo.waves.base.repository.jpa

import cc.miaooo.waves.base.entity.Shop
import cc.miaooo.waves.base.repository.ShopRepository
import cc.miaooo.waves.common.enum.SalesPlatform
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaShopRepositoryInner : JpaRepository<Shop, Long> {
    fun findByShopCode(shopCode: String): Shop?
    fun existsByShopCode(shopCode: String): Boolean
    fun findByStatusOrderByShopCodeAsc(status: Int): List<Shop>

    @Query(
        """
        SELECT s FROM Shop s
        WHERE (:salesPlatform IS NULL OR s.salesPlatform = :salesPlatform)
          AND (:status IS NULL OR s.status = :status)
          AND (:keyword IS NULL OR LOWER(s.shopCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(s.shopName) LIKE LOWER(CONCAT('%', :keyword, '%')))
        ORDER BY s.shopCode ASC
        """,
    )
    fun search(
        @Param("salesPlatform") salesPlatform: SalesPlatform?,
        @Param("status") status: Int?,
        @Param("keyword") keyword: String?,
        pageable: Pageable,
    ): Page<Shop>
}

@Repository
@Profile("db")
class JpaShopRepositoryAdapter(
    private val inner: JpaShopRepositoryInner,
) : ShopRepository {

    override fun save(entity: Shop): Shop = inner.save(entity)
    override fun findById(id: Long): Shop? = inner.findById(id).orElse(null)
    override fun findAll(): List<Shop> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<Shop> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByShopCode(shopCode: String): Shop? = inner.findByShopCode(shopCode)
    override fun existsByShopCode(shopCode: String): Boolean = inner.existsByShopCode(shopCode)
    override fun findActive(): List<Shop> = inner.findByStatusOrderByShopCodeAsc(1)
    override fun search(
        salesPlatform: SalesPlatform?,
        status: Int?,
        keyword: String?,
        pageable: Pageable,
    ): Page<Shop> = inner.search(salesPlatform, status, keyword?.trim()?.takeIf { it.isNotEmpty() }, pageable)
}
