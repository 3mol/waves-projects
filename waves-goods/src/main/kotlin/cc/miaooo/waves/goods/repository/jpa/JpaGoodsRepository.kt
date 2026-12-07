package cc.miaooo.waves.goods.repository.jpa

import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.goods.entity.Goods
import cc.miaooo.waves.goods.repository.GoodsRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaGoodsRepositoryInner : JpaRepository<Goods, Long> {
    fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): Goods?
    fun existsByShopCodeAndPlatformSku(shopCode: String, platformSku: String): Boolean
    fun findByPlatformSku(platformSku: String): List<Goods>
    fun findByRelatedSkuCode(skuCode: String): List<Goods>
    fun findBySalesStatus(status: SalesStatus): List<Goods>
    fun findByShopCodeOrderByIdDesc(shopCode: String): List<Goods>
    fun findByShopCodeAndSalesStatusOrderByIdDesc(shopCode: String, salesStatus: SalesStatus): List<Goods>

    @Query(
        """
        SELECT g FROM Goods g
        WHERE (:shopCode IS NULL OR g.shopCode = :shopCode)
          AND (:salesPlatform IS NULL OR g.salesPlatform = :salesPlatform)
          AND (:salesStatus IS NULL OR g.salesStatus = :salesStatus)
        ORDER BY g.id DESC
        """,
    )
    fun search(
        @Param("shopCode") shopCode: String?,
        @Param("salesPlatform") salesPlatform: String?,
        @Param("salesStatus") salesStatus: SalesStatus?,
        pageable: Pageable,
    ): Page<Goods>
}

@Repository
@Profile("db")
class JpaGoodsRepositoryAdapter(
    private val inner: JpaGoodsRepositoryInner,
) : GoodsRepository {

    override fun save(entity: Goods): Goods = inner.save(entity)

    override fun findById(id: Long): Goods? = inner.findById(id).orElse(null)

    override fun findAll(): List<Goods> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Goods> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): Goods? =
        inner.findByShopCodeAndPlatformSku(shopCode, platformSku)

    override fun existsByShopCodeAndPlatformSku(shopCode: String, platformSku: String): Boolean =
        inner.existsByShopCodeAndPlatformSku(shopCode, platformSku)

    override fun listByPlatformSku(platformSku: String): List<Goods> =
        inner.findByPlatformSku(platformSku)

    override fun listByRelatedSkuCode(skuCode: String): List<Goods> = inner.findByRelatedSkuCode(skuCode)

    override fun listBySalesStatus(status: SalesStatus): List<Goods> = inner.findBySalesStatus(status)

    override fun listByShopCode(shopCode: String, salesStatus: SalesStatus?): List<Goods> =
        if (salesStatus == null) {
            inner.findByShopCodeOrderByIdDesc(shopCode)
        } else {
            inner.findByShopCodeAndSalesStatusOrderByIdDesc(shopCode, salesStatus)
        }

    override fun search(
        shopCode: String?,
        salesPlatform: String?,
        salesStatus: SalesStatus?,
        pageable: Pageable,
    ): Page<Goods> = inner.search(shopCode, salesPlatform, salesStatus, pageable)
}
