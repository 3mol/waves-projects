package cc.miaooo.waves.base.dto

import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import java.time.LocalDateTime

data class CreateDictTypeRequest(
    @field:NotBlank(message = "字典类型编码不能为空")
    val code: String,
    @field:NotBlank(message = "字典类型名称不能为空")
    val name: String,
    val description: String = "",
)

data class UpdateDictTypeRequest(
    @field:NotBlank(message = "字典类型名称不能为空")
    val name: String,
    val description: String = "",
    @field:Min(0)
    @field:Max(1)
    val status: Int = 1,
)

data class DictTypeResponse(
    val id: Long?,
    val code: String,
    val name: String,
    val description: String,
    val builtIn: Boolean,
    val status: Int,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class CreateDictItemRequest(
    @field:NotBlank(message = "字典项编码不能为空")
    val itemCode: String,
    @field:NotBlank(message = "字典项展示名不能为空")
    val itemLabel: String,
    val sortOrder: Int = 0,
    val extraJson: String? = null,
)

data class UpdateDictItemRequest(
    @field:NotBlank(message = "字典项展示名不能为空")
    val itemLabel: String,
    val sortOrder: Int = 0,
    val extraJson: String? = null,
    @field:Min(0)
    @field:Max(1)
    val status: Int = 1,
)

data class DictItemResponse(
    val id: Long?,
    val dictTypeCode: String,
    val itemCode: String,
    val itemLabel: String,
    val sortOrder: Int,
    val extraJson: String?,
    val status: Int,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class DictOptionResponse(
    val code: String,
    val label: String,
)

data class DictValidationResponse(
    val typeCode: String,
    val valid: Boolean,
    val invalidCodes: List<String>,
)
