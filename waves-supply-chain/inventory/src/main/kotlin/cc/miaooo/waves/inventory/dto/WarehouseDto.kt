package cc.miaooo.waves.inventory.dto

import cc.miaooo.waves.common.enum.WarehouseType
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import java.time.LocalDateTime

data class CreateWarehouseRequest(
    @field:NotBlank(message = "仓库编码不能为空")
    val code: String,

    @field:NotBlank(message = "仓库名称不能为空")
    val name: String,

    val address: String = "",

    val type: WarehouseType = WarehouseType.SELF_OWNED,

    val countryCode: String? = null,

    val regionCode: String? = null,
)

data class UpdateWarehouseRequest(
    @field:NotBlank(message = "仓库名称不能为空")
    val name: String,

    val address: String = "",

    val type: WarehouseType = WarehouseType.SELF_OWNED,

    @field:Min(value = 0, message = "status必须为0或1")
    val status: Int = 1,

    val countryCode: String? = null,

    val regionCode: String? = null,
)

data class WarehouseResponse(
    val id: Long?,
    val code: String,
    val name: String,
    val address: String,
    val type: WarehouseType,
    val status: Int,
    val countryCode: String? = null,
    val regionCode: String? = null,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)
