package cc.miaooo.waves.settlement.repository.jpa

import cc.miaooo.waves.common.enum.SettlementOrderStatus
import cc.miaooo.waves.settlement.entity.SettlementOrder
import cc.miaooo.waves.settlement.repository.SettlementOrderRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaSettlementOrderRepositoryInner : JpaRepository<SettlementOrder, Long> {
    fun findBySettlementOrderCode(code: String): SettlementOrder?
    fun existsBySettlementOrderCode(code: String): Boolean
    fun countByStatus(status: SettlementOrderStatus): Long
}

@Repository
@Profile("db")
class JpaSettlementOrderRepositoryAdapter(
    private val inner: JpaSettlementOrderRepositoryInner,
) : SettlementOrderRepository {

    override fun save(entity: SettlementOrder): SettlementOrder = inner.save(entity)

    override fun findById(id: Long): SettlementOrder? = inner.findById(id).orElse(null)

    override fun findAll(): List<SettlementOrder> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<SettlementOrder> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): SettlementOrder? = inner.findBySettlementOrderCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsBySettlementOrderCode(code)

    override fun countByStatus(status: SettlementOrderStatus): Long = inner.countByStatus(status)
}
