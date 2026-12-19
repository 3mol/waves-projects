package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.purchase.entity.ReceiveOrderItem
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal

@Tag("purchase")
class PurchaseCostCalculatorTest {

    @Test
    @DisplayName("含税录入：行含税总额整体剔税，未税 + 税额严格等于含税总额")
    fun shouldSplitGrossIntoExclTaxAndTaxWhenTaxIncluded() {
        val line = PurchaseCostCalculator.taxLine(BigDecimal("113.00"), 3, taxIncluded = true, taxRate = BigDecimal("0.1300"))

        assertThat(line.lineGross).isEqualByComparingTo("339.0000")
        assertThat(line.lineExclTax).isEqualByComparingTo("300.0000")
        assertThat(line.lineTax).isEqualByComparingTo("39.0000")
        assertThat(line.unitPriceExclTax).isEqualByComparingTo("100.0000")
        assertThat(line.unitTaxAmount).isEqualByComparingTo("13.0000")
        assertThat(line.lineExclTax.add(line.lineTax)).isEqualByComparingTo(line.lineGross)
    }

    @Test
    @DisplayName("含税录入出现除不尽金额：行金额按 4 位小数 HALF_UP 舍入，未税 + 税额仍精确等于含税总额")
    fun shouldKeepGrossIdentityWhenDivisionIsInexact() {
        val line = PurchaseCostCalculator.taxLine(BigDecimal("10.00"), 3, taxIncluded = true, taxRate = BigDecimal("0.1300"))

        assertThat(line.lineGross).isEqualByComparingTo("30.0000")
        // 30 / 1.13 = 26.548672… → 26.5487；税额取差额而不是各自舍入，恒等式不破
        assertThat(line.lineExclTax).isEqualByComparingTo("26.5487")
        assertThat(line.lineTax).isEqualByComparingTo("3.4513")
        assertThat(line.unitPriceExclTax).isEqualByComparingTo("8.8496")
        assertThat(line.unitTaxAmount).isEqualByComparingTo("1.1504")
        assertThat(line.lineExclTax.add(line.lineTax)).isEqualByComparingTo(line.lineGross)
    }

    @Test
    @DisplayName("未税录入：税额按行未税总额计算，含税总额 = 未税 + 税额")
    fun shouldComputeTaxOnTopWhenTaxExcluded() {
        val line = PurchaseCostCalculator.taxLine(BigDecimal("100"), 3, taxIncluded = false, taxRate = BigDecimal("0.1300"))

        assertThat(line.lineExclTax).isEqualByComparingTo("300.0000")
        assertThat(line.lineTax).isEqualByComparingTo("39.0000")
        assertThat(line.lineGross).isEqualByComparingTo("339.0000")
        assertThat(line.unitPriceExclTax).isEqualByComparingTo("100.0000")
        assertThat(line.unitTaxAmount).isEqualByComparingTo("13.0000")
    }

    @Test
    @DisplayName("未税录入且零税率（老数据）：含税总额等于未税总额，税额与单位税额为 0")
    fun shouldKeepLegacyBehaviourWhenTaxRateIsZero() {
        val line = PurchaseCostCalculator.taxLine(BigDecimal("12.00"), 5, taxIncluded = false, taxRate = BigDecimal.ZERO)

        assertThat(line.lineGross).isEqualByComparingTo("60.00")
        assertThat(line.lineExclTax).isEqualByComparingTo("60.0000")
        assertThat(line.lineTax).isEqualByComparingTo("0.0000")
        assertThat(line.unitTaxAmount).isEqualByComparingTo("0.0000")
    }

    @Test
    @DisplayName("到仓单位成本：本位币未税货款 + 附加费后摊到数量，6 位小数 HALF_UP")
    fun shouldComputeLandedUnitCostBase() {
        assertThat(PurchaseCostCalculator.landedUnitCostBase(BigDecimal("300"), BigDecimal("7.2"), BigDecimal("60"), 3))
            .isEqualByComparingTo("740.000000")
        assertThat(PurchaseCostCalculator.landedUnitCostBase(BigDecimal("100"), BigDecimal.ONE, BigDecimal.ZERO, 3))
            .isEqualByComparingTo("33.333333")
        // 2 / 3 = 0.666666…6 → HALF_UP 进位到 0.666667
        assertThat(PurchaseCostCalculator.landedUnitCostBase(BigDecimal("2"), BigDecimal.ONE, BigDecimal.ZERO, 3))
            .isEqualByComparingTo("0.666667")
    }

    @Test
    @DisplayName("收货行累加附加费：行总成本精确累加增量，单位附加费与到仓单位成本同步重算")
    fun shouldAccumulateExtraCostOnReceiveLine() {
        val line = ReceiveOrderItem("PO-1", "SKU-1", 6).apply {
            unitGoodsCostBase = BigDecimal("20.000000")
            unitExtraCostBase = BigDecimal("10.000000")
            unitLandedCostBase = BigDecimal("30.000000")
            totalCostBase = BigDecimal("180.0000")
        }

        PurchaseCostCalculator.addExtraCost(line, BigDecimal("12.0000"))

        assertThat(line.totalCostBase).isEqualByComparingTo("192.0000")
        assertThat(line.unitExtraCostBase).isEqualByComparingTo("12.000000")
        assertThat(line.unitLandedCostBase).isEqualByComparingTo("32.000000")

        // 红冲：把原先补录的 60 冲回，单位附加费回到货款口径
        PurchaseCostCalculator.addExtraCost(line, BigDecimal("-72.0000"))

        assertThat(line.totalCostBase).isEqualByComparingTo("120.0000")
        assertThat(line.unitExtraCostBase).isEqualByComparingTo("0.000000")
        assertThat(line.unitLandedCostBase).isEqualByComparingTo("20.000000")
    }

    @Test
    @DisplayName("币种归一化：去空白转大写；空白或超过 16 位返回 9109")
    fun shouldNormalizeCurrencyCode() {
        assertThat(PurchaseCostCalculator.normalizeCurrencyCode("  usd ")).isEqualTo("USD")

        assertThatThrownBy { PurchaseCostCalculator.normalizeCurrencyCode("   ") }
            .isInstanceOfSatisfying(BusinessException::class.java) { assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_INVALID) }
        assertThatThrownBy { PurchaseCostCalculator.normalizeCurrencyCode("ABCDEFGHIJKLMNOPQ") }
            .isInstanceOfSatisfying(BusinessException::class.java) { assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_INVALID) }
    }

    @Test
    @DisplayName("金额与单位成本除法、税率均按各自精度 HALF_UP 舍入")
    fun shouldRoundWithHalfUpAtTargetScales() {
        assertThat(PurchaseCostCalculator.divideAmount(BigDecimal("1"), BigDecimal("8"))).isEqualByComparingTo("0.1250")
        assertThat(PurchaseCostCalculator.roundAmount(BigDecimal("0.00005"))).isEqualByComparingTo("0.0001")
        assertThat(PurchaseCostCalculator.roundUnitCost(BigDecimal("0.0000005"))).isEqualByComparingTo("0.000001")
        assertThat(PurchaseCostCalculator.divideUnitCost(BigDecimal("1"), BigDecimal("3"))).isEqualByComparingTo("0.333333")
        assertThat(PurchaseCostCalculator.normalizeTaxRate(BigDecimal("0.13"))).isEqualTo(BigDecimal("0.1300"))
        assertThat(PurchaseCostCalculator.ZERO_AMOUNT.scale()).isEqualTo(4)
        assertThat(PurchaseCostCalculator.IDENTITY_RATE).isEqualTo(BigDecimal("1.000000"))
    }
}
