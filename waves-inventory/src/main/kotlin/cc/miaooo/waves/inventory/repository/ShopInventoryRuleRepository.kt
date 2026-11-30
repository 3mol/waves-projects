package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.ShopInventoryRule

interface ShopInventoryRuleRepository : Repository<ShopInventoryRule, Long> {
    fun findByShopCode(shopCode: String): ShopInventoryRule?
    fun findAllOrdered(): List<ShopInventoryRule>
}
