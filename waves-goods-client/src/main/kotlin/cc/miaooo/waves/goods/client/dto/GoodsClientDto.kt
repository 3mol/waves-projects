package cc.miaooo.waves.goods.client.dto

import java.math.BigDecimal

data class SkuClientResponse(
    val id: Long? = null,
    val skuCode: String = "",
    val name: String = "",
    val price: BigDecimal = BigDecimal.ZERO
)
