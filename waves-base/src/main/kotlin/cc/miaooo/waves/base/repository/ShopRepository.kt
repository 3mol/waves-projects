package cc.miaooo.waves.base.repository

import cc.miaooo.waves.base.entity.Shop
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.repository.Repository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface ShopRepository : Repository<Shop, Long> {
    fun findByShopCode(shopCode: String): Shop?
    fun existsByShopCode(shopCode: String): Boolean
    fun findActive(): List<Shop>
    fun search(
        salesPlatform: SalesPlatform?,
        status: Int?,
        keyword: String?,
        pageable: Pageable,
    ): Page<Shop>
}
