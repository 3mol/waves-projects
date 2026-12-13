package cc.miaooo.waves.purchase.entity

import java.math.BigDecimal

/**
 * 采购单据财务字段的默认值，与 Flyway V3 的列默认值保持一致：
 * 历史数据与未传新字段的老接口统一表现为「人民币、汇率 1、未税、零税率」。
 */
internal const val DEFAULT_CURRENCY_CODE = "CNY"

/** 恒等汇率 `1.000000`（6 位小数）。 */
internal val IDENTITY_EXCHANGE_RATE: BigDecimal = BigDecimal.ONE.setScale(6)
