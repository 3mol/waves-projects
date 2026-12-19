package cc.miaooo.waves.settlement.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.PaymentChannel
import cc.miaooo.waves.common.enum.PaymentDirection
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal
import java.time.LocalDateTime

@Entity
@Table(
    name = "payment",
    uniqueConstraints = [UniqueConstraint(columnNames = ["payment_code"])],
)
class Payment : BaseEntity() {

    @Column(name = "payment_code", nullable = false)
    var paymentCode: String = ""

    @Column(name = "settlement_order_code", nullable = false)
    var settlementOrderCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var direction: PaymentDirection = PaymentDirection.PAYMENT

    @Column(nullable = false, precision = 19, scale = 4)
    var amount: BigDecimal = BigDecimal.ZERO

    @Column(name = "paid_at", nullable = false)
    var paidAt: LocalDateTime = LocalDateTime.now()

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var channel: PaymentChannel = PaymentChannel.BANK_TRANSFER

    @Column(name = "voucher_no")
    var voucherNo: String? = null

    @Column
    var remark: String? = null

    @Column(name = "currency_code", nullable = false, length = 16)
    var currencyCode: String = "CNY"

    @Column(name = "exchange_rate", nullable = false, precision = 19, scale = 6)
    var exchangeRate: BigDecimal = BigDecimal.ONE

    @Column(name = "amount_base", nullable = false, precision = 19, scale = 4)
    var amountBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "fx_gain_loss_base", nullable = false, precision = 19, scale = 4)
    var fxGainLossBase: BigDecimal = BigDecimal.ZERO
}
