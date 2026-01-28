package cc.miaooo.waves.goods.dto

import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal

data class CreateGoodsRequest(
    @field:NotBlank(message = "商品名称不能为空")
    val name: String,

    val description: String = "",

    @field:NotNull(message = "商品价格不能为空")
    @field:Min(value = 0, message = "商品价格不能为负数")
    val price: BigDecimal,

    @field:NotNull(message = "库存不能为空")
    @field:Min(value = 0, message = "库存不能为负数")
    val stock: Int
)

data class GoodsResponse(
    val id: Long,
    val name: String,
    val description: String,
    val price: BigDecimal,
    val stock: Int,
    val status: Int
)
