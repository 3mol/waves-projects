package cc.miaooo.waves.purchase.repository.jpa

import cc.miaooo.waves.purchase.entity.PurchaseOrder
import cc.miaooo.waves.purchase.repository.PurchaseOrderRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaPurchaseOrderRepositoryInner : JpaRepository<PurchaseOrder, Long> {
    fun findByPurchaseOrderCode(code: String): PurchaseOrder?
    fun existsByPurchaseOrderCode(code: String): Boolean
}

@Repository
@Profile("db")
class JpaPurchaseOrderRepositoryAdapter(
    private val inner: JpaPurchaseOrderRepositoryInner,
) : PurchaseOrderRepository {

    override fun save(entity: PurchaseOrder): PurchaseOrder = inner.save(entity)
    override fun findById(id: Long): PurchaseOrder? = inner.findById(id).orElse(null)
    override fun findAll(): List<PurchaseOrder> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<PurchaseOrder> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByCode(code: String): PurchaseOrder? = inner.findByPurchaseOrderCode(code)
    override fun existsByCode(code: String): Boolean = inner.existsByPurchaseOrderCode(code)
}
