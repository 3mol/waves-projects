package cc.miaooo.waves.settlement.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.settlement.entity.Payment

interface PaymentRepository : Repository<Payment, Long> {

    fun findByCode(paymentCode: String): Payment?

    fun listBySettlementOrderCode(settlementOrderCode: String): List<Payment>
}
