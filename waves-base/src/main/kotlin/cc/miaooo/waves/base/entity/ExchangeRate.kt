package cc.miaooo.waves.base.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.ExchangeRateSource
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Index
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.math.BigDecimal
import java.time.LocalDate

/**
 * 汇率主数据（V4__exchange_rate.sql）：1 单位 [fromCurrency] = [rate] 单位 [toCurrency]。
 * 币种对 + 生效日期唯一；`status` 沿用 base 服务既有约定（1=启用，0=停用）。
 */
@Entity
@Table(
    name = "exchange_rate",
    uniqueConstraints = [
        UniqueConstraint(
            name = "uk_exchange_rate_pair_date",
            columnNames = ["from_currency", "to_currency", "effective_date"],
        ),
    ],
    indexes = [
        Index(name = "idx_exchange_rate_lookup", columnList = "from_currency, to_currency, status, effective_date DESC"),
    ],
)
class ExchangeRate : BaseEntity() {

    @Column(name = "from_currency", nullable = false, length = 16)
    var fromCurrency: String = ""

    @Column(name = "to_currency", nullable = false, length = 16)
    var toCurrency: String = ""

    // 精度与 Flyway 列 NUMERIC(19, 6) 对齐；入库前由 Service 统一舍入到 6 位小数，保证双 profile 落库值一致
    @Column(name = "rate", nullable = false, precision = 19, scale = 6)
    var rate: BigDecimal = BigDecimal.ONE

    @Column(name = "effective_date", nullable = false)
    var effectiveDate: LocalDate = LocalDate.now()

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 32)
    var source: ExchangeRateSource = ExchangeRateSource.MANUAL

    @Column(name = "remark", length = 255)
    var remark: String? = null

    @Column(name = "status", nullable = false)
    var status: Int = 1

    // 乐观锁：db profile 下并发修改同一条汇率时后提交者撞版本冲突（9001 可重试）
    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0L
}
