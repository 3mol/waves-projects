package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.goods.entity.Goods

interface GoodsRepository : Repository<Goods, Long> {

    fun findByPlatformSku(platformSku: String): Goods?

    fun existsByPlatformSku(platformSku: String): Boolean

    fun listByRelatedSkuCode(skuCode: String): List<Goods>

    fun listBySalesStatus(status: SalesStatus): List<Goods>
}
