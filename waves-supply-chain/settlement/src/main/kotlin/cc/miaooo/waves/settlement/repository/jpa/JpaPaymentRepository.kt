package cc.miaooo.waves.settlement.repository.jpa

import cc.miaooo.waves.settlement.entity.Payment
import cc.miaooo.waves.settlement.repository.PaymentRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaPaymentRepositoryInner : JpaRepository<Payment, Long> {
    fun findByPaymentCode(code: String): Payment?
    fun findBySettlementOrderCodeOrderByIdAsc(settlementOrderCode: String): List<Payment>
}

@Repository
@Profile("db")
class JpaPaymentRepositoryAdapter(
    private val inner: JpaPaymentRepositoryInner,
) : PaymentRepository {

    override fun save(entity: Payment): Payment = inner.save(entity)

    override fun findById(id: Long): Payment? = inner.findById(id).orElse(null)

    override fun findAll(): List<Payment> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Payment> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(paymentCode: String): Payment? = inner.findByPaymentCode(paymentCode)

    override fun listBySettlementOrderCode(settlementOrderCode: String): List<Payment> =
        inner.findBySettlementOrderCodeOrderByIdAsc(settlementOrderCode)
}
