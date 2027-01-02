package cc.miaooo.waves.base.dto

import cc.miaooo.waves.common.enum.ExchangeRateSource
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 新建汇率请求。
 * 入参在 ExchangeRateService 内统一校验并返回汇率域错误码（空值或数值非法 = 9109、币种不在字典 = 9104），
 * 因此字段声明为可空、不使用 Bean Validation——缺失字段同样得到 9109，而不是笼统的 400/500。
 */
data class CreateExchangeRateRequest(
    /** 源币种代码（ISO 4217，大小写不敏感，入库前统一大写），必须在 CURRENCY 字典内启用 */
    val fromCurrency: String? = null,
    /** 目标币种代码，规则同 fromCurrency */
    val toCurrency: String? = null,
    /** 汇率：1 单位源币种兑换 rate 单位目标币种，必须大于 0；超过 6 位小数按 HALF_UP 舍入 */
    val rate: BigDecimal? = null,
    /** 生效日期（含当日），格式 yyyy-MM-dd */
    val effectiveDate: LocalDate? = null,
    /** 备注，最长 255 字符 */
    val remark: String? = null,
)

/**
 * 更新汇率请求（PUT 整体覆盖语义）。
 * 币种对是汇率记录的业务主键、不可修改：录错币种时请停用原记录后新建。
 */
data class UpdateExchangeRateRequest(
    /** 汇率，规则同 CreateExchangeRateRequest.rate */
    val rate: BigDecimal? = null,
    /** 生效日期（含当日），格式 yyyy-MM-dd */
    val effectiveDate: LocalDate? = null,
    /** 状态：1=启用，0=停用；缺省为 1 */
    val status: Int = 1,
    /** 备注，最长 255 字符，传 null 清空 */
    val remark: String? = null,
)

data class ExchangeRateResponse(
    val id: Long?,
    val fromCurrency: String,
    val toCurrency: String,
    val rate: BigDecimal,
    val effectiveDate: LocalDate,
    val source: ExchangeRateSource,
    val remark: String?,
    val status: Int,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class ResolvedExchangeRateResponse(
    val fromCurrency: String,
    val toCurrency: String,
    /** 6 位小数的生效汇率：amount(to) = amount(from) × rate */
    val rate: BigDecimal,
    /** 实际命中的汇率记录的生效日期；同币种恒等汇率时等于 asOfDate */
    val effectiveDate: LocalDate,
    /** 解析基准日期 */
    val asOfDate: LocalDate,
    /** 是否由反向汇率（to -> from）取倒数得到 */
    val inverted: Boolean,
    val source: ExchangeRateSource,
)
