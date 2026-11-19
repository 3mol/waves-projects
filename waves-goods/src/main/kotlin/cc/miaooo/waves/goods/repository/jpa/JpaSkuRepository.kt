package cc.miaooo.waves.goods.repository.jpa

import cc.miaooo.waves.goods.entity.Sku
import cc.miaooo.waves.goods.repository.SkuRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaSkuRepositoryInner : JpaRepository<Sku, Long> {
    fun findBySkuCode(skuCode: String): Sku?
    fun existsBySkuCode(skuCode: String): Boolean
    fun findBySpuCode(spuCode: String): List<Sku>
    fun findBySkuCodeIn(skuCodes: Collection<String>): List<Sku>
}

@Repository
@Profile("db")
class JpaSkuRepositoryAdapter(
    private val inner: JpaSkuRepositoryInner,
) : SkuRepository {

    override fun save(entity: Sku): Sku = inner.save(entity)

    override fun findById(id: Long): Sku? = inner.findById(id).orElse(null)

    override fun findAll(): List<Sku> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Sku> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findBySkuCode(skuCode: String): Sku? = inner.findBySkuCode(skuCode)

    override fun existsBySkuCode(skuCode: String): Boolean = inner.existsBySkuCode(skuCode)

    override fun listBySpuCode(spuCode: String): List<Sku> = inner.findBySpuCode(spuCode)

    override fun findBySkuCodeIn(skuCodes: List<String>): List<Sku> = inner.findBySkuCodeIn(skuCodes)
}
