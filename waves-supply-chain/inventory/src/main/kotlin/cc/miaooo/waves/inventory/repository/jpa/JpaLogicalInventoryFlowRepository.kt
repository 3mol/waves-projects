package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.LogicalInventoryFlow
import cc.miaooo.waves.inventory.repository.LogicalInventoryFlowRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaLogicalInventoryFlowRepositoryInner : JpaRepository<LogicalInventoryFlow, Long> {
    fun findAllByOrderByCreatedAtDescIdDesc(pageable: Pageable): Page<LogicalInventoryFlow>
    fun findByShopCodeOrderByCreatedAtDescIdDesc(shopCode: String, pageable: Pageable): Page<LogicalInventoryFlow>
    fun findBySkuCodeOrderByCreatedAtDescIdDesc(skuCode: String, pageable: Pageable): Page<LogicalInventoryFlow>
    fun findByShopCodeAndSkuCodeOrderByCreatedAtDescIdDesc(
        shopCode: String,
        skuCode: String,
        pageable: Pageable,
    ): Page<LogicalInventoryFlow>
}

@Repository
@Profile("db")
class JpaLogicalInventoryFlowRepositoryAdapter(
    private val inner: JpaLogicalInventoryFlowRepositoryInner,
) : LogicalInventoryFlowRepository {

    override fun save(entity: LogicalInventoryFlow): LogicalInventoryFlow = inner.save(entity)
    override fun findById(id: Long): LogicalInventoryFlow? = inner.findById(id).orElse(null)
    override fun findAll(): List<LogicalInventoryFlow> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<LogicalInventoryFlow> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun search(shopCode: String?, skuCode: String?, pageable: Pageable): Page<LogicalInventoryFlow> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normSku = skuCode?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            normShop != null && normSku != null ->
                inner.findByShopCodeAndSkuCodeOrderByCreatedAtDescIdDesc(normShop, normSku, pageable)
            normShop != null ->
                inner.findByShopCodeOrderByCreatedAtDescIdDesc(normShop, pageable)
            normSku != null ->
                inner.findBySkuCodeOrderByCreatedAtDescIdDesc(normSku, pageable)
            else ->
                inner.findAllByOrderByCreatedAtDescIdDesc(pageable)
        }
    }
}
