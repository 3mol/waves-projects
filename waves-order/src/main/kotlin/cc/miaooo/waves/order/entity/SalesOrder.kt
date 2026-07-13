package cc.miaooo.waves.order.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import java.math.BigDecimal

class SalesOrder : BaseEntity() {

    var salesOrderCode: String = ""

    var platformOrderNo: String = ""

    var salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    var status: SalesOrderStatus = SalesOrderStatus.PENDING

    var totalAmount: BigDecimal = BigDecimal.ZERO

    var items: MutableList<SalesOrderItem> = mutableListOf()
}

class SalesOrderItem(
    var platformSku: String = "",
    var productSku: String = "",
    var quantity: Int = 0,
    var unitPrice: BigDecimal = BigDecimal.ZERO
)
