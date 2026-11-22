package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.common.enum.InboundSourceType
import cc.miaooo.waves.inventory.entity.InboundOrder
import cc.miaooo.waves.inventory.repository.InboundOrderRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaInboundOrderRepositoryInner : JpaRepository<InboundOrder, Long> {
    fun findByInboundOrderCode(code: String): InboundOrder?
    fun existsByInboundOrderCode(code: String): Boolean
    fun findByStatusIn(statuses: List<InboundOrderStatus>, pageable: Pageable): Page<InboundOrder>
    fun countByStatus(status: InboundOrderStatus): Long
    fun countBySourceType(sourceType: InboundSourceType): Long
}

@Repository
@Profile("db")
class JpaInboundOrderRepositoryAdapter(
    private val inner: JpaInboundOrderRepositoryInner,
) : InboundOrderRepository {

    override fun save(entity: InboundOrder): InboundOrder = inner.save(entity)
    override fun findById(id: Long): InboundOrder? = inner.findById(id).orElse(null)
    override fun findAll(): List<InboundOrder> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<InboundOrder> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByCode(code: String): InboundOrder? = inner.findByInboundOrderCode(code)
    override fun existsByCode(code: String): Boolean = inner.existsByInboundOrderCode(code)

    override fun findByStatusIn(
        statuses: List<InboundOrderStatus>,
        pageable: Pageable,
    ): Page<InboundOrder> = inner.findByStatusIn(statuses, pageable)

    override fun countByStatus(status: InboundOrderStatus): Long = inner.countByStatus(status)

    override fun countBySourceType(sourceType: InboundSourceType): Long = inner.countBySourceType(sourceType)
}
