package cc.miaooo.waves.stats.translator

import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.exception.BusinessException
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.ZoneId

object StatsTranslationSupport {
    val STATS_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    fun scaleAmount(value: BigDecimal): BigDecimal = value.setScale(4, RoundingMode.HALF_UP)

    fun scaleUnitCost(value: BigDecimal): BigDecimal = value.setScale(6, RoundingMode.HALF_UP)

    fun resolveBaseAmount(payload: SettlementItemPayload): BigDecimal =
        scaleAmount(payload.amountBase ?: payload.amount.multiply(payload.exchangeRate))

    fun resolveTaxAmountBase(payload: SettlementItemPayload): BigDecimal =
        scaleAmount(payload.taxAmount.multiply(payload.exchangeRate))

    fun requireNonBlank(value: String?, fieldName: String): String {
        val trimmed = value?.trim()
        if (trimmed.isNullOrEmpty()) {
            throw BusinessException(
                BusinessException.STATS_FACT_TRANSLATION_FAILED,
                "统计事件翻译失败：缺少必填字段 $fieldName",
            )
        }
        return trimmed
    }

    fun requireNonNegative(value: Int, fieldName: String): Int {
        if (value < 0) {
            throw BusinessException(
                BusinessException.STATS_FACT_TRANSLATION_FAILED,
                "统计事件翻译失败：字段 $fieldName 不能为负数 ($value)",
            )
        }
        return value
    }

    fun requireNonNegative(value: Long, fieldName: String): Long {
        if (value < 0L) {
            throw BusinessException(
                BusinessException.STATS_FACT_TRANSLATION_FAILED,
                "统计事件翻译失败：字段 $fieldName 不能为负数 ($value)",
            )
        }
        return value
    }

    fun requireNonNegative(value: BigDecimal, fieldName: String): BigDecimal {
        if (value.signum() < 0) {
            throw BusinessException(
                BusinessException.STATS_FACT_TRANSLATION_FAILED,
                "统计事件翻译失败：字段 $fieldName 不能为负数 ($value)",
            )
        }
        return value
    }
}
