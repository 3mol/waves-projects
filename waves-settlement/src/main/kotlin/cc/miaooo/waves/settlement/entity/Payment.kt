package cc.miaooo.waves.settlement.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.PaymentChannel
import cc.miaooo.waves.common.enum.PaymentDirection
import java.math.BigDecimal
import java.time.LocalDateTime

class Payment : BaseEntity() {
    var paymentCode: String = ""
    var settlementOrderCode: String = ""
    var direction: PaymentDirection = PaymentDirection.PAYMENT
    var amount: BigDecimal = BigDecimal.ZERO
    var paidAt: LocalDateTime = LocalDateTime.now()
    var channel: PaymentChannel = PaymentChannel.BANK_TRANSFER
    var voucherNo: String? = null
    var remark: String? = null
}
