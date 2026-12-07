package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.ShopSkuInventoryRule
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryShopSkuInventoryRuleRepository :
    InMemoryRepository<ShopSkuInventoryRule>(),
    ShopSkuInventoryRuleRepository {

    override fun findByShopCodeAndSkuCode(shopCode: String, skuCode: String): ShopSkuInventoryRule? =
        store.values.find { it.shopCode == shopCode && it.skuCode == skuCode }

    override fun listByShopCode(shopCode: String): List<ShopSkuInventoryRule> =
        store.values.filter { it.shopCode == shopCode }.sortedBy { it.skuCode }

    override fun listBySkuCode(skuCode: String): List<ShopSkuInventoryRule> =
        store.values.filter { it.skuCode == skuCode }.sortedBy { it.shopCode }

    override fun findAllOrdered(): List<ShopSkuInventoryRule> =
        store.values.sortedWith(compareBy({ it.shopCode }, { it.skuCode }))

    override fun deleteByShopCodeAndSkuCode(shopCode: String, skuCode: String): Boolean {
        val target = findByShopCodeAndSkuCode(shopCode, skuCode) ?: return false
        return deleteById(target.id!!)
    }
}
