package cc.miaooo.waves.order.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.OrderStatus
import java.math.BigDecimal

class Order : BaseEntity() {

    var goodsId: Long = 0

    var goodsName: String = ""

    var quantity: Int = 0

    var unitPrice: BigDecimal = BigDecimal.ZERO

    var totalPrice: BigDecimal = BigDecimal.ZERO

    var status: OrderStatus = OrderStatus.PENDING

    var userId: String = "default-user"
}
