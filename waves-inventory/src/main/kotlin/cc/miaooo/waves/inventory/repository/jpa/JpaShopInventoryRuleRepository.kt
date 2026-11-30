package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.ShopInventoryRule
import cc.miaooo.waves.inventory.repository.ShopInventoryRuleRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaShopInventoryRuleRepositoryInner : JpaRepository<ShopInventoryRule, Long> {
    fun findByShopCode(shopCode: String): ShopInventoryRule?
    fun findAllByOrderByShopCodeAsc(): List<ShopInventoryRule>
}

@Repository
@Profile("db")
class JpaShopInventoryRuleRepositoryAdapter(
    private val inner: JpaShopInventoryRuleRepositoryInner,
) : ShopInventoryRuleRepository {

    override fun save(entity: ShopInventoryRule): ShopInventoryRule = inner.save(entity)
    override fun findById(id: Long): ShopInventoryRule? = inner.findById(id).orElse(null)
    override fun findAll(): List<ShopInventoryRule> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<ShopInventoryRule> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByShopCode(shopCode: String): ShopInventoryRule? = inner.findByShopCode(shopCode)
    override fun findAllOrdered(): List<ShopInventoryRule> = inner.findAllByOrderByShopCodeAsc()
}
