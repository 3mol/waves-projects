package cc.miaooo.waves.inventory.service

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class InventoryWacCalculatorTest {

    @Test
    fun `inbound, outbound, and clearance zero out residual cost accurately`() {
        val empty = InventoryWacCalculator.CostState(
            qty = 0,
            totalCostBase = InventoryWacCalculator.ZERO_AMOUNT,
            unitCost = InventoryWacCalculator.ZERO_UNIT_COST,
        )

        // 入库 3 件共 10.00 -> P1 = 3.333333
        val in1 = InventoryWacCalculator.applyInbound(empty, 3, BigDecimal("10.00"))
        assertThat(in1.qtyAfter).isEqualTo(3)
        assertThat(in1.totalCostAfter).isEqualByComparingTo("10.0000")
        assertThat(in1.unitCostAfter).isEqualByComparingTo("3.333333")

        // 卖 1 件 -> cOut = 3.3333, 剩 6.6667, P2 = 3.333350
        val out1 = InventoryWacCalculator.applyOutbound(
            InventoryWacCalculator.CostState(in1.qtyAfter, in1.totalCostAfter, in1.unitCostAfter),
            1,
        )
        assertThat(out1.qtyAfter).isEqualTo(2)
        assertThat(out1.costDeltaBase).isEqualByComparingTo("-3.3333")
        assertThat(out1.totalCostAfter).isEqualByComparingTo("6.6667")
        assertThat(out1.unitCostAfter).isEqualByComparingTo("3.333350")

        // 清仓卖 2 件 -> 强制结转 6.6667, 总额归 0, 保留参考均价 3.333350
        val out2 = InventoryWacCalculator.applyOutbound(
            InventoryWacCalculator.CostState(out1.qtyAfter, out1.totalCostAfter, out1.unitCostAfter),
            2,
        )
        assertThat(out2.qtyAfter).isEqualTo(0)
        assertThat(out2.costDeltaBase).isEqualByComparingTo("-6.6667")
        assertThat(out2.totalCostAfter).isEqualByComparingTo("0.0000")
        assertThat(out2.unitCostAfter).isEqualByComparingTo("3.333350")
    }

    @Test
    fun `outbound caps cost deduction at current total cost if unit cost overshoots`() {
        val state = InventoryWacCalculator.CostState(
            qty = 5,
            totalCostBase = BigDecimal("10.0000"),
            unitCost = BigDecimal("10.000000"),
        )
        val out = InventoryWacCalculator.applyOutbound(state, 2)
        assertThat(out.qtyAfter).isEqualTo(3)
        assertThat(out.costDeltaBase).isEqualByComparingTo("-10.0000")
        assertThat(out.totalCostAfter).isEqualByComparingTo("0.0000")
    }

    @Test
    fun `purchase return handles normal deduction, clearance variance, and negative floor protection`() {
        val normalState = InventoryWacCalculator.CostState(
            qty = 10,
            totalCostBase = BigDecimal("1000.0000"),
            unitCost = BigDecimal("100.000000"),
        )
        val normal = InventoryWacCalculator.applyPurchaseReturn(normalState, 4, BigDecimal("360.0000"))
        assertThat(normal.qtyAfter).isEqualTo(6)
        assertThat(normal.totalCostAfter).isEqualByComparingTo("640.0000")
        assertThat(normal.costDeltaBase).isEqualByComparingTo("-360.0000")
        assertThat(normal.varianceAmountBase).isEqualByComparingTo("0.0000")

        // 清仓退货：退货额大于当前结存 -> 总额清零并记录正价差
        val clearance = InventoryWacCalculator.applyPurchaseReturn(normalState, 10, BigDecimal("1100.0000"))
        assertThat(clearance.qtyAfter).isEqualTo(0)
        assertThat(clearance.totalCostAfter).isEqualByComparingTo("0.0000")
        assertThat(clearance.unitCostAfter).isEqualByComparingTo("100.000000")
        assertThat(clearance.varianceAmountBase).isEqualByComparingTo("100.0000")

        // 部分退货但金额大于结存 -> 防负保护：总额/均价清零，差额入 variance
        val floor = InventoryWacCalculator.applyPurchaseReturn(normalState, 2, BigDecimal("1200.0000"))
        assertThat(floor.qtyAfter).isEqualTo(8)
        assertThat(floor.totalCostAfter).isEqualByComparingTo("0.0000")
        assertThat(floor.unitCostAfter).isEqualByComparingTo("0.000000")
        assertThat(floor.costDeltaBase).isEqualByComparingTo("-1000.0000")
        assertThat(floor.varianceAmountBase).isEqualByComparingTo("200.0000")
    }

    @Test
    fun `freight allocation splits by value with remainder absorbed on last item and falls back to quantity`() {
        val byValue = InventoryWacCalculator.allocateFreight(
            totalFreightBase = BigDecimal("100.0000"),
            items = listOf(
                InventoryWacCalculator.FreightAllocationItem("SKU-A", 1, BigDecimal("100.0000")),
                InventoryWacCalculator.FreightAllocationItem("SKU-B", 1, BigDecimal("100.0000")),
                InventoryWacCalculator.FreightAllocationItem("SKU-C", 1, BigDecimal("100.0000")),
            ),
        )
        assertThat(byValue["SKU-A"]).isEqualByComparingTo("33.3333")
        assertThat(byValue["SKU-B"]).isEqualByComparingTo("33.3333")
        assertThat(byValue["SKU-C"]).isEqualByComparingTo("33.3334")
        assertThat(byValue.values.fold(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("100.0000")

        val byQty = InventoryWacCalculator.allocateFreight(
            totalFreightBase = BigDecimal("90.0000"),
            items = listOf(
                InventoryWacCalculator.FreightAllocationItem("SKU-A", 1, BigDecimal.ZERO),
                InventoryWacCalculator.FreightAllocationItem("SKU-B", 2, BigDecimal.ZERO),
            ),
        )
        assertThat(byQty["SKU-A"]).isEqualByComparingTo("30.0000")
        assertThat(byQty["SKU-B"]).isEqualByComparingTo("60.0000")

        val zeroFreight = InventoryWacCalculator.allocateFreight(
            totalFreightBase = BigDecimal.ZERO,
            items = listOf(InventoryWacCalculator.FreightAllocationItem("SKU-A", 2, BigDecimal("50.00"))),
        )
        assertThat(zeroFreight["SKU-A"]).isEqualByComparingTo("0.0000")

        val zeroQtyAndValue = InventoryWacCalculator.allocateFreight(
            totalFreightBase = BigDecimal("50.0000"),
            items = listOf(InventoryWacCalculator.FreightAllocationItem("SKU-A", 0, BigDecimal.ZERO)),
        )
        assertThat(zeroQtyAndValue["SKU-A"]).isEqualByComparingTo("0.0000")

        assertThat(InventoryWacCalculator.allocateFreight(BigDecimal("10.00"), emptyList())).isEmpty()
    }
}
