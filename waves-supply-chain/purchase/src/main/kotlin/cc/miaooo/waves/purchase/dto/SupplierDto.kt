package cc.miaooo.waves.purchase.dto

import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import java.time.LocalDateTime

data class CreateSupplierRequest(
    @field:NotBlank(message = "供应商编码不能为空")
    val code: String,

    @field:NotBlank(message = "供应商名称不能为空")
    val name: String,

    val contactName: String = "",

    val contactPhone: String = "",

    val address: String = "",

    val sourcePlatform: String = "",

    val externalMemberId: String = "",

    val shopUrl: String = "",
)

data class UpdateSupplierRequest(
    @field:NotBlank(message = "供应商名称不能为空")
    val name: String,

    val contactName: String = "",

    val contactPhone: String = "",

    val address: String = "",

    @field:Min(value = 0, message = "status必须为0或1")
    val status: Int = 1,

    val sourcePlatform: String = "",

    val externalMemberId: String = "",

    val shopUrl: String = "",
)

data class SupplierResponse(
    val id: Long?,
    val code: String,
    val name: String,
    val contactName: String,
    val contactPhone: String,
    val address: String,
    val status: Int,
    val sourcePlatform: String = "",
    val externalMemberId: String = "",
    val shopUrl: String = "",
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)
