package cc.miaooo.waves.base.dto

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.secret.ShopSecretConfig
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import java.time.LocalDateTime

data class CreateShopRequest(
    @field:NotBlank(message = "店铺编码不能为空")
    val shopCode: String,
    @field:NotBlank(message = "店铺名称不能为空")
    val shopName: String,
    val salesPlatform: SalesPlatform,
    val countryCode: String? = null,
    val platformConfigJson: String? = null,
    val secretConfig: ShopSecretConfig? = null,
)

data class UpdateShopRequest(
    @field:NotBlank(message = "店铺名称不能为空")
    val shopName: String,
    val salesPlatform: SalesPlatform,
    val countryCode: String? = null,
    @field:Min(0)
    @field:Max(1)
    val status: Int = 1,
    val platformConfigJson: String? = null,
    val secretConfig: ShopSecretConfig? = null,
)

data class ShopResponse(
    val id: Long?,
    val shopCode: String,
    val shopName: String,
    val salesPlatform: SalesPlatform,
    val countryCode: String?,
    val status: Int,
    val platformConfigJson: String?,
    val secretConfig: ShopSecretConfig = ShopSecretConfig(),
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)
