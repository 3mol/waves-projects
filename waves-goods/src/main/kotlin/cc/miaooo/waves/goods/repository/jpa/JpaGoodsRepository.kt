package cc.miaooo.waves.goods.repository.jpa

import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.goods.entity.Goods
import cc.miaooo.waves.goods.repository.GoodsRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaGoodsRepositoryInner : JpaRepository<Goods, Long> {
    fun findByPlatformSku(platformSku: String): Goods?
    fun existsByPlatformSku(platformSku: String): Boolean
    fun findByRelatedSkuCode(skuCode: String): List<Goods>
    fun findBySalesStatus(status: SalesStatus): List<Goods>
}

@Repository
@Profile("db")
class JpaGoodsRepositoryAdapter(
    private val inner: JpaGoodsRepositoryInner,
) : GoodsRepository {

    override fun save(entity: Goods): Goods = inner.save(entity)

    override fun findById(id: Long): Goods? = inner.findById(id).orElse(null)

    override fun findAll(): List<Goods> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Goods> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByPlatformSku(platformSku: String): Goods? = inner.findByPlatformSku(platformSku)

    override fun existsByPlatformSku(platformSku: String): Boolean = inner.existsByPlatformSku(platformSku)

    override fun listByRelatedSkuCode(skuCode: String): List<Goods> = inner.findByRelatedSkuCode(skuCode)

    override fun listBySalesStatus(status: SalesStatus): List<Goods> = inner.findBySalesStatus(status)
}
