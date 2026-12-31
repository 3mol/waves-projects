package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.ShopSkuInventoryRule
import cc.miaooo.waves.inventory.repository.ShopSkuInventoryRuleRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaShopSkuInventoryRuleRepositoryInner : JpaRepository<ShopSkuInventoryRule, Long> {
    fun findByShopCodeAndSkuCode(shopCode: String, skuCode: String): ShopSkuInventoryRule?
    fun findByShopCodeOrderBySkuCodeAsc(shopCode: String): List<ShopSkuInventoryRule>
    fun findBySkuCodeOrderByShopCodeAsc(skuCode: String): List<ShopSkuInventoryRule>
    fun findAllByOrderByShopCodeAscSkuCodeAsc(): List<ShopSkuInventoryRule>
    fun deleteByShopCodeAndSkuCode(shopCode: String, skuCode: String): Long
}

@Repository
@Profile("db")
class JpaShopSkuInventoryRuleRepositoryAdapter(
    private val inner: JpaShopSkuInventoryRuleRepositoryInner,
) : ShopSkuInventoryRuleRepository {

    override fun save(entity: ShopSkuInventoryRule): ShopSkuInventoryRule = inner.save(entity)
    override fun findById(id: Long): ShopSkuInventoryRule? = inner.findById(id).orElse(null)
    override fun findAll(): List<ShopSkuInventoryRule> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<ShopSkuInventoryRule> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByShopCodeAndSkuCode(shopCode: String, skuCode: String): ShopSkuInventoryRule? =
        inner.findByShopCodeAndSkuCode(shopCode, skuCode)

    override fun listByShopCode(shopCode: String): List<ShopSkuInventoryRule> =
        inner.findByShopCodeOrderBySkuCodeAsc(shopCode)

    override fun listBySkuCode(skuCode: String): List<ShopSkuInventoryRule> =
        inner.findBySkuCodeOrderByShopCodeAsc(skuCode)

    override fun findAllOrdered(): List<ShopSkuInventoryRule> =
        inner.findAllByOrderByShopCodeAscSkuCodeAsc()

    override fun deleteByShopCodeAndSkuCode(shopCode: String, skuCode: String): Boolean =
        inner.deleteByShopCodeAndSkuCode(shopCode, skuCode) > 0L
}
