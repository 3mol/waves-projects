package cc.miaooo.waves.goods.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal

class Goods : BaseEntity() {

    @field:NotBlank(message = "商品名称不能为空")
    var name: String = ""

    var description: String = ""

    @field:NotNull(message = "商品价格不能为空")
    @field:Min(value = 0, message = "商品价格不能为负数")
    var price: BigDecimal = BigDecimal.ZERO

    @field:NotNull(message = "库存不能为空")
    @field:Min(value = 0, message = "库存不能为负数")
    var stock: Int = 0

    var status: Int = 1 // 1: 上架, 0: 下架
}
