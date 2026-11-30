package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.ShopInventoryRule
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryShopInventoryRuleRepository :
    InMemoryRepository<ShopInventoryRule>(),
    ShopInventoryRuleRepository {

    override fun findByShopCode(shopCode: String): ShopInventoryRule? =
        store.values.find { it.shopCode == shopCode }

    override fun findAllOrdered(): List<ShopInventoryRule> =
        store.values.sortedBy { it.shopCode }
}
