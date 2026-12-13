package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.exception.BusinessException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal

@Tag("purchase")
class PurchaseCostAllocatorTest {

    private fun line(skuCode: String, quantity: Int, amountExclTax: String, weight: String? = null) = CostAllocationLine(
        skuCode = skuCode,
        quantity = quantity,
        amountExclTax = BigDecimal(amountExclTax),
        weight = weight?.let(::BigDecimal),
    )

    private fun assertInvalid(block: () -> Unit) {
        assertThatThrownBy(block)
            .isInstanceOfSatisfying(BusinessException::class.java) {
                assertThat(it.code).isEqualTo(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID)
            }
    }

    @Test
    @DisplayName("按金额分摊：权重取行未税货款，分摊额与权重同比例且权重基数落 4 位小数")
    fun shouldAllocateByAmount() {
        val allocations = PurchaseCostAllocator.allocate(
            BigDecimal("100"),
            CostAllocationMethod.BY_AMOUNT,
            listOf(line("SKU-1", 2, "300.0000"), line("SKU-2", 5, "100.0000")),
        )

        assertThat(allocations).hasSize(2)
        assertThat(allocations[0].skuCode).isEqualTo("SKU-1")
        assertThat(allocations[0].weightBasis).isEqualByComparingTo("300.0000")
        assertThat(allocations[0].allocatedAmountBase).isEqualByComparingTo("75.0000")
        assertThat(allocations[1].weightBasis).isEqualByComparingTo("100.0000")
        assertThat(allocations[1].allocatedAmountBase).isEqualByComparingTo("25.0000")
    }

    @Test
    @DisplayName("按数量分摊：前 n-1 行四舍五入，末行吞尾差使合计精确等于总额")
    fun shouldAllocateByQuantityWithZeroRemainder() {
        val allocations = PurchaseCostAllocator.allocate(
            BigDecimal("100"),
            CostAllocationMethod.BY_QUANTITY,
            listOf(line("SKU-1", 10, "0"), line("SKU-2", 5, "0")),
        )

        assertThat(allocations[0].allocatedAmountBase).isEqualByComparingTo("66.6667")
        assertThat(allocations[1].allocatedAmountBase).isEqualByComparingTo("33.3333")
        assertThat(allocations.sumOf { it.allocatedAmountBase }).isEqualByComparingTo("100.0000")
        assertThat(allocations.map { it.weightBasis }).containsExactly(BigDecimal("10.0000"), BigDecimal("5.0000"))
    }

    @Test
    @DisplayName("按权重分摊：三等分时前两行各 33.3333，末行 33.3334")
    fun shouldAllocateByWeightAndLetLastLineAbsorbRemainder() {
        val allocations = PurchaseCostAllocator.allocate(
            BigDecimal("100"),
            CostAllocationMethod.BY_WEIGHT,
            listOf(line("A", 1, "0", "1"), line("B", 1, "0", "1"), line("C", 1, "0", "1")),
        )

        assertThat(allocations.map { it.allocatedAmountBase.toPlainString() })
            .containsExactly("33.3333", "33.3333", "33.3334")
        assertThat(allocations.map { it.skuCode }).containsExactly("A", "B", "C")
    }

    @Test
    @DisplayName("负数总额（红冲）：各行取负且合计精确等于负总额")
    fun shouldAllocateNegativeAmountSymmetrically() {
        val lines = listOf(line("SKU-1", 10, "0"), line("SKU-2", 5, "0"))
        val posted = PurchaseCostAllocator.allocate(BigDecimal("100"), CostAllocationMethod.BY_QUANTITY, lines)
        val reversed = PurchaseCostAllocator.allocate(BigDecimal("-100"), CostAllocationMethod.BY_QUANTITY, lines)

        assertThat(reversed.sumOf { it.allocatedAmountBase }).isEqualByComparingTo("-100.0000")
        // 逐行与当初过账的分摊相加恰好为 0：红冲金额与落账金额精确对称
        for (index in lines.indices) {
            assertThat(posted[index].allocatedAmountBase.add(reversed[index].allocatedAmountBase)).isEqualByComparingTo("0")
        }
    }

    @Test
    @DisplayName("单行独占全额，零权重行分不到金额")
    fun shouldGiveWholeAmountToSingleLineAndNothingToZeroWeightLine() {
        val single = PurchaseCostAllocator.allocate(BigDecimal("33.3333"), CostAllocationMethod.BY_AMOUNT, listOf(line("A", 3, "10")))
        assertThat(single.single().allocatedAmountBase).isEqualByComparingTo("33.3333")

        val withFreeLine = PurchaseCostAllocator.allocate(
            BigDecimal("100"),
            CostAllocationMethod.BY_AMOUNT,
            listOf(line("FREE", 2, "0.0000"), line("PAID", 1, "50.0000")),
        )
        assertThat(withFreeLine[0].allocatedAmountBase).isEqualByComparingTo("0.0000")
        assertThat(withFreeLine[1].allocatedAmountBase).isEqualByComparingTo("100.0000")
    }

    @Test
    @DisplayName("多行任意权重下合计守恒：正负总额、三种分摊方法均严格等于被分摊金额")
    fun shouldConserveTotalForEveryMethodAndSign() {
        val lines = listOf(
            line("A", 7, "123.4567", "2.5"),
            line("B", 13, "0.0001", "7.25"),
            line("C", 1, "999.9999", "0.3"),
            line("D", 40, "45.6700", "10"),
            line("E", 2, "0.0000", "0.05"),
        )
        for (method in CostAllocationMethod.entries) {
            for (amount in listOf("1000", "0.0001", "-777.7777", "33.3333")) {
                val allocations = PurchaseCostAllocator.allocate(BigDecimal(amount), method, lines)

                assertThat(allocations.sumOf { it.allocatedAmountBase })
                    .describedAs("%s × %s", method, amount)
                    .isEqualByComparingTo(amount)
            }
        }
    }

    @Test
    @DisplayName("总额先按 4 位小数舍入再分摊")
    fun shouldRoundTotalBeforeAllocating() {
        val allocations = PurchaseCostAllocator.allocate(
            BigDecimal("100.00004"),
            CostAllocationMethod.BY_QUANTITY,
            listOf(line("A", 1, "0"), line("B", 1, "0")),
        )

        assertThat(allocations.sumOf { it.allocatedAmountBase }).isEqualByComparingTo("100.0000")
    }

    @Test
    @DisplayName("分摊行为空时返回 4020")
    fun shouldRejectEmptyLines() {
        assertInvalid { PurchaseCostAllocator.allocate(BigDecimal.ONE, CostAllocationMethod.BY_QUANTITY, emptyList()) }
    }

    @Test
    @DisplayName("按金额分摊且未税货款合计为 0（全零单价赠品单）时返回 4020")
    fun shouldRejectByAmountWhenTotalWeightIsNotPositive() {
        assertInvalid {
            PurchaseCostAllocator.allocate(
                BigDecimal("100"),
                CostAllocationMethod.BY_AMOUNT,
                listOf(line("A", 1, "0.0000"), line("B", 1, "0.0000")),
            )
        }
    }

    @Test
    @DisplayName("按数量分摊且数量合计为 0 时返回 4020")
    fun shouldRejectByQuantityWhenTotalWeightIsNotPositive() {
        assertInvalid {
            PurchaseCostAllocator.allocate(BigDecimal("100"), CostAllocationMethod.BY_QUANTITY, listOf(line("A", 0, "0")))
        }
    }

    @Test
    @DisplayName("按权重分摊：任一行权重缺失或不大于 0 时返回 4020")
    fun shouldRejectByWeightWhenAnyWeightMissingOrNotPositive() {
        val missing = listOf(line("A", 1, "0", "3"), line("B", 1, "0"))
        assertInvalid { PurchaseCostAllocator.allocate(BigDecimal("100"), CostAllocationMethod.BY_WEIGHT, missing) }

        val zero = listOf(line("A", 1, "0", "3"), line("B", 1, "0", "0"))
        assertInvalid { PurchaseCostAllocator.allocate(BigDecimal("100"), CostAllocationMethod.BY_WEIGHT, zero) }

        val negative = listOf(line("A", 1, "0", "3"), line("B", 1, "0", "-1"))
        assertInvalid { PurchaseCostAllocator.allocate(BigDecimal("100"), CostAllocationMethod.BY_WEIGHT, negative) }
    }

    @Test
    @DisplayName("按金额分摊出现负的未税货款时返回 4020")
    fun shouldRejectNegativeAmountWeight() {
        assertInvalid {
            PurchaseCostAllocator.allocate(
                BigDecimal("100"),
                CostAllocationMethod.BY_AMOUNT,
                listOf(line("A", 1, "150.0000"), line("B", 1, "-50.0000")),
            )
        }
    }
}
