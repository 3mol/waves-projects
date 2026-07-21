package cc.miaooo.waves.order.repository.jpa

import cc.miaooo.waves.order.entity.FulfillmentOrder
import cc.miaooo.waves.order.repository.FulfillmentOrderRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaFulfillmentOrderRepositoryInner : JpaRepository<FulfillmentOrder, Long> {
    fun findByFulfillmentOrderCode(code: String): FulfillmentOrder?
    fun existsByFulfillmentOrderCode(code: String): Boolean
    fun findBySalesOrderCode(salesOrderCode: String): List<FulfillmentOrder>
}

@Repository
@Profile("db")
class JpaFulfillmentOrderRepositoryAdapter(
    private val inner: JpaFulfillmentOrderRepositoryInner,
) : FulfillmentOrderRepository {

    override fun save(entity: FulfillmentOrder): FulfillmentOrder = inner.save(entity)

    override fun findById(id: Long): FulfillmentOrder? = inner.findById(id).orElse(null)

    override fun findAll(): List<FulfillmentOrder> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<FulfillmentOrder> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): FulfillmentOrder? = inner.findByFulfillmentOrderCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByFulfillmentOrderCode(code)

    override fun listBySalesOrderCode(salesOrderCode: String): List<FulfillmentOrder> =
        inner.findBySalesOrderCode(salesOrderCode)
}
