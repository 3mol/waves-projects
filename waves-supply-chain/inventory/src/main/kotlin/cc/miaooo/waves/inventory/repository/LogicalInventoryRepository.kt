package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.LogicalInventory
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface LogicalInventoryRepository : Repository<LogicalInventory, Long> {
    fun findByShopCodeAndSkuCode(shopCode: String, skuCode: String): LogicalInventory?
    fun listBySkuCode(skuCode: String): List<LogicalInventory>
    fun listByShopCode(shopCode: String): List<LogicalInventory>
    fun search(
        shopCode: String?,
        skuCode: String?,
        scopeKey: String?,
        pageable: Pageable,
    ): Page<LogicalInventory>
    fun deleteByShopCodeAndSkuCode(shopCode: String, skuCode: String): Boolean
}
