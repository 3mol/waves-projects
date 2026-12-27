package cc.miaooo.waves.ordersync.listing.repository

import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.ordersync.listing.entity.LocalGoodsListing

interface LocalGoodsListingRepository : Repository<LocalGoodsListing, Long> {
    fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): LocalGoodsListing?
    fun findBySalesStatus(salesStatus: SalesStatus): List<LocalGoodsListing>
    fun clear()
}
