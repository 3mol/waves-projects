package cc.miaooo.waves.settlement.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.settlement.entity.Payment
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryPaymentRepository : InMemoryRepository<Payment>(), PaymentRepository {

    override fun findByCode(paymentCode: String): Payment? =
        store.values.find { it.paymentCode == paymentCode }

    override fun listBySettlementOrderCode(settlementOrderCode: String): List<Payment> =
        store.values.filter { it.settlementOrderCode == settlementOrderCode }
            .sortedBy { it.id }
            .toList()
}
