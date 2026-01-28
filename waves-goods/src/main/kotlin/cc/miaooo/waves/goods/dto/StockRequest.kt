package cc.miaooo.waves.goods.dto

import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull

data class ReduceStockRequest(
    @field:NotNull(message = "商品ID不能为空")
    val goodsId: Long,

    @field:NotNull(message = "数量不能为空")
    @field:Min(value = 1, message = "数量必须大于0")
    val quantity: Int
)

data class AddStockRequest(
    @field:NotNull(message = "商品ID不能为空")
    val goodsId: Long,

    @field:NotNull(message = "数量不能为空")
    @field:Min(value = 1, message = "数量必须大于0")
    val quantity: Int
)
