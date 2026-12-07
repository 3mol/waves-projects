package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.goods.entity.Goods
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface GoodsRepository : Repository<Goods, Long> {

    fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): Goods?

    fun existsByShopCodeAndPlatformSku(shopCode: String, platformSku: String): Boolean

    fun listByPlatformSku(platformSku: String): List<Goods>

    fun listByRelatedSkuCode(skuCode: String): List<Goods>

    fun listBySalesStatus(status: SalesStatus): List<Goods>

    fun listByShopCode(shopCode: String, salesStatus: SalesStatus? = null): List<Goods>

    fun search(
        shopCode: String?,
        salesPlatform: String?,
        salesStatus: SalesStatus?,
        pageable: Pageable,
    ): Page<Goods>
}
