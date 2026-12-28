package cc.miaooo.waves.base.client.dto

import cc.miaooo.waves.common.enum.ExchangeRateSource
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.secret.ShopSecretConfig
import java.math.BigDecimal
import java.time.LocalDate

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
    val secretConfig: ShopSecretConfig? = null,
)

/** 汇率主数据记录，字段与 waves-base 的 ExchangeRateResponse 对齐。 */
data class ExchangeRateClientResponse(
    val id: Long?,
    val fromCurrency: String,
    val toCurrency: String,
    /** 6 位小数：1 单位源币种 = rate 单位目标币种 */
    val rate: BigDecimal,
    val effectiveDate: LocalDate,
    val source: ExchangeRateSource,
    val remark: String? = null,
    /** 1=启用，0=停用 */
    val status: Int,
)

/** 按业务日期解析出的生效汇率，字段与 waves-base 的 ResolvedExchangeRateResponse 对齐。 */
data class ResolvedExchangeRateClientResponse(
    val fromCurrency: String,
    val toCurrency: String,
    val rate: BigDecimal,
    /** 实际命中的汇率记录的生效日期；同币种恒等汇率时等于 asOfDate */
    val effectiveDate: LocalDate,
    val asOfDate: LocalDate,
    /** 是否由反向汇率（to -> from）取倒数得到 */
    val inverted: Boolean,
    val source: ExchangeRateSource,
)
