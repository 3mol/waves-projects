package cc.miaooo.waves.inventory.dto

import cc.miaooo.waves.common.dto.SkuQty
import jakarta.validation.Valid
import jakarta.validation.constraints.NotEmpty

data class ConfirmPartialRequest(
    @field:NotEmpty(message = "部分确认明细不能为空")
    @field:Valid
    val items: List<SkuQty>,
    val shipmentCode: String? = null,
    val destinationWarehouseCode: String? = null,
)
