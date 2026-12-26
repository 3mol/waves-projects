package cc.miaooo.waves.ordersync.listing.repository.jpa

import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.ordersync.listing.entity.LocalGoodsListing
import cc.miaooo.waves.ordersync.listing.repository.LocalGoodsListingRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaLocalGoodsListingRepositoryInner : JpaRepository<LocalGoodsListing, Long> {
    fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): LocalGoodsListing?
    fun findBySalesStatusOrderByShopCodeAscPlatformSkuAsc(salesStatus: SalesStatus): List<LocalGoodsListing>
}

@Repository
@Profile("db")
class JpaLocalGoodsListingRepositoryAdapter(
    private val inner: JpaLocalGoodsListingRepositoryInner,
) : LocalGoodsListingRepository {

    override fun save(entity: LocalGoodsListing): LocalGoodsListing = inner.save(entity)
    override fun findById(id: Long): LocalGoodsListing? = inner.findById(id).orElse(null)
    override fun findAll(): List<LocalGoodsListing> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<LocalGoodsListing> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): LocalGoodsListing? =
        inner.findByShopCodeAndPlatformSku(shopCode.trim().uppercase(), platformSku.trim())

    override fun findBySalesStatus(salesStatus: SalesStatus): List<LocalGoodsListing> =
        inner.findBySalesStatusOrderByShopCodeAscPlatformSkuAsc(salesStatus)

    override fun clear() {
        inner.deleteAllInBatch()
    }
}
