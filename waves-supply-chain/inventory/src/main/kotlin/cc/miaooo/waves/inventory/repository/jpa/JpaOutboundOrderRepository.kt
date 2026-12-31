package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.common.enum.OutboundOrderStatus
import cc.miaooo.waves.inventory.entity.OutboundOrder
import cc.miaooo.waves.inventory.repository.OutboundOrderRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaOutboundOrderRepositoryInner : JpaRepository<OutboundOrder, Long> {
    fun findByOutboundOrderCode(code: String): OutboundOrder?
    fun existsByOutboundOrderCode(code: String): Boolean
    fun findByStatusIn(statuses: List<OutboundOrderStatus>, pageable: Pageable): Page<OutboundOrder>
    fun countByStatus(status: OutboundOrderStatus): Long
}

@Repository
@Profile("db")
class JpaOutboundOrderRepositoryAdapter(
    private val inner: JpaOutboundOrderRepositoryInner,
) : OutboundOrderRepository {

    override fun save(entity: OutboundOrder): OutboundOrder = inner.save(entity)
    override fun findById(id: Long): OutboundOrder? = inner.findById(id).orElse(null)
    override fun findAll(): List<OutboundOrder> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<OutboundOrder> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByCode(code: String): OutboundOrder? = inner.findByOutboundOrderCode(code)
    override fun existsByCode(code: String): Boolean = inner.existsByOutboundOrderCode(code)

    override fun findByStatusIn(
        statuses: List<OutboundOrderStatus>,
        pageable: Pageable,
    ): Page<OutboundOrder> = inner.findByStatusIn(statuses, pageable)

    override fun countByStatus(status: OutboundOrderStatus): Long = inner.countByStatus(status)
}
