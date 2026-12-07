package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.SellableInventorySnapshot
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface SellableInventorySnapshotRepository : Repository<SellableInventorySnapshot, Long> {
    fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): SellableInventorySnapshot?
    fun listBySkuCode(skuCode: String): List<SellableInventorySnapshot>
    fun listByShopCode(shopCode: String): List<SellableInventorySnapshot>
    fun search(
        shopCode: String?,
        skuCode: String?,
        platformSku: String?,
        pageable: Pageable,
    ): Page<SellableInventorySnapshot>
    fun findDistinctSkuCodes(): Set<String>
}
