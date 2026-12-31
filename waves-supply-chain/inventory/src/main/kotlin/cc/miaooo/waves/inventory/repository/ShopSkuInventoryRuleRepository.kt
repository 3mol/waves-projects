package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.ShopSkuInventoryRule

interface ShopSkuInventoryRuleRepository : Repository<ShopSkuInventoryRule, Long> {
    fun findByShopCodeAndSkuCode(shopCode: String, skuCode: String): ShopSkuInventoryRule?
    fun listByShopCode(shopCode: String): List<ShopSkuInventoryRule>
    fun listBySkuCode(skuCode: String): List<ShopSkuInventoryRule>
    fun findAllOrdered(): List<ShopSkuInventoryRule>
    fun deleteByShopCodeAndSkuCode(shopCode: String, skuCode: String): Boolean
}
