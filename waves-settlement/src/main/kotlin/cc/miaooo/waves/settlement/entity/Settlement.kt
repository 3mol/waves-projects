package cc.miaooo.waves.settlement.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SettlementStatus
import java.math.BigDecimal

class Settlement : BaseEntity() {

    var orderId: Long = 0

    var orderNo: String = ""

    var amount: BigDecimal = BigDecimal.ZERO

    var status: SettlementStatus = SettlementStatus.PENDING

    var userId: String = "default-user"
}
