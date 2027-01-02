package cc.miaooo.waves.logistics.dto

import cc.miaooo.waves.common.enum.ChannelType
import jakarta.validation.constraints.NotBlank
import java.time.LocalDateTime

data class CreateLogisticsChannelRequest(
    @field:NotBlank(message = "渠道编码不能为空")
    val code: String,

    @field:NotBlank(message = "渠道名称不能为空")
    val name: String,

    @field:NotBlank(message = "承运商不能为空")
    val carrier: String,

    val type: ChannelType = ChannelType.INTERNATIONAL_EXPRESS,

    val supportedLogisticsAttributes: List<String> = emptyList(),

    val enabled: Boolean = true
)

data class UpdateLogisticsChannelRequest(
    val name: String? = null,
    val carrier: String? = null,
    val type: ChannelType? = null,
    val supportedLogisticsAttributes: List<String>? = null,
    val enabled: Boolean? = null
)

data class LogisticsChannelResponse(
    val id: Long?,
    val code: String,
    val name: String,
    val carrier: String,
    val type: ChannelType,
    val supportedLogisticsAttributes: List<String>,
    val enabled: Boolean,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)
