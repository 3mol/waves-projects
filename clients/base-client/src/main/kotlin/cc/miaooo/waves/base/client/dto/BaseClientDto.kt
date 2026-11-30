package cc.miaooo.waves.base.client.dto

import cc.miaooo.waves.common.enum.SalesPlatform

data class DictOptionClientResponse(
    val code: String,
    val label: String,
)

data class DictValidationClientResponse(
    val typeCode: String,
    val valid: Boolean,
    val invalidCodes: List<String> = emptyList(),
)

data class ShopClientResponse(
    val id: Long?,
    val shopCode: String,
    val shopName: String,
    val salesPlatform: SalesPlatform,
    val countryCode: String? = null,
    val status: Int,
)
