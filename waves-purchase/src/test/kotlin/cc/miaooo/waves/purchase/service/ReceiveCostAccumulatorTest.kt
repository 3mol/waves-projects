package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.common.event.PurchaseCostAdjusted
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import cc.miaooo.waves.purchase.entity.ReceiveOrderItem
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/** 收货单行成本累计器：同一收货单同一 SKU 的增量归并与行成本更新。 */
@Tag("purchase")
class ReceiveCostAccumulatorTest {

    private val source = CostAdjustmentSource(
        documentCode = "PCC-1",
        purchaseOrderCode = "PO-1",
        adjustmentType = CostAdjustmentType.BLUE_SUPPLEMENT,
        reasonCode = "PURCHASE_EXTRA_COST",
        reasonDetail = "分摊",
        operatorId = "U-1",
    )

    private fun receiveOrder(vararg quantities: Int): ReceiveOrder = ReceiveOrder().apply {
        receiveOrderCode = "RO-1"
        supplierCode = "SUP-1"
        warehouseCode = "WH-1"
        status = ReceiveOrderStatus.CONFIRMED
        for (quantity in quantities) {
            items += ReceiveOrderItem("PO-1", "SKU-1", quantity).apply {
                unitGoodsCostBase = BigDecimal("10.000000")
                unitLandedCostBase = BigDecimal("10.000000")
                totalCostBase = BigDecimal(quantity * 10)
            }
        }
    }

    @Test
    @DisplayName("同一收货单同一 SKU 多次累计合并为一条事件，事件增量为各次之和")
    fun shouldMergeDeltasForSameSku() {
        val accumulator = ReceiveCostAccumulator()
        val receiveOrder = receiveOrder(6)

        accumulator.record(receiveOrder, "SKU-1", BigDecimal("30.0000"))
        accumulator.record(receiveOrder, "SKU-1", BigDecimal("12.0000"))

        val events = accumulator.toEvents(source)
        assertThat(events).hasSize(1)
        assertThat(events.single().payload.deltaCostBase).isEqualByComparingTo("42")
        assertThat(events.single().payload.originalBatchQty).isEqualTo(6)
        assertThat(receiveOrder.items.single().totalCostBase).isEqualByComparingTo("102")
        assertThat(accumulator.receiveOrders).containsExactly(receiveOrder)
    }

    @Test
    @DisplayName("同一 SKU 在收货单上有多行时按行数量分摊增量，各行的单位附加费与到仓单位成本同步刷新")
    fun shouldSplitDeltaAcrossLinesOfSameSku() {
        val accumulator = ReceiveCostAccumulator()
        val receiveOrder = receiveOrder(2, 1)

        accumulator.record(receiveOrder, "SKU-1", BigDecimal("100.0000"))

        // 100 × 2 / 3 = 66.6667，末行吞尾差 33.3333
        assertThat(receiveOrder.items.map { it.totalCostBase }).containsExactly(BigDecimal("86.6667"), BigDecimal("43.3333"))
        assertThat(receiveOrder.items.map { it.unitExtraCostBase }).containsExactly(BigDecimal("33.333350"), BigDecimal("33.333300"))
        assertThat(receiveOrder.items.map { it.unitLandedCostBase }).containsExactly(BigDecimal("43.333350"), BigDecimal("43.333300"))
        val event = accumulator.toEvents(source).single()
        assertThat(event.aggregateId).isEqualTo("WH-1:SKU-1")
        assertThat(event.payload.deltaCostBase).isEqualByComparingTo("100")
        assertThat(event.payload.originalBatchQty).isEqualTo(3)
    }

    @Test
    @DisplayName("增量合计为 0 的 SKU 不发事件；收货单上没有该 SKU 的行时返回 4006")
    fun shouldSkipZeroDeltaAndRejectMissingLine() {
        val accumulator = ReceiveCostAccumulator()
        val receiveOrder = receiveOrder(6)

        accumulator.record(receiveOrder, "SKU-1", BigDecimal("30.0000"))
        accumulator.record(receiveOrder, "SKU-1", BigDecimal("-30.0000"))
        assertThat(accumulator.toEvents(source)).isEmpty()

        val error = assertThrows(BusinessException::class.java) { accumulator.record(receiveOrder, "SKU-X", BigDecimal.ONE) }
        assertThat(error.code).isEqualTo(BusinessException.RO_NOT_FOUND)
    }

    @Test
    @DisplayName("事件载荷携带来源单据、原入库单编码与当期重算模式")
    fun shouldCarrySourceDocumentInEventPayload() {
        val accumulator = ReceiveCostAccumulator()
        accumulator.record(receiveOrder(6), "SKU-1", BigDecimal("30.0000"))

        val event: PurchaseCostAdjusted = accumulator.toEvents(source).single()
        val payload = event.payload
        assertThat(payload.adjustmentCode).isEqualTo("PCC-1")
        assertThat(payload.purchaseOrderCode).isEqualTo("PO-1")
        assertThat(payload.receiveOrderCode).isEqualTo("RO-1")
        assertThat(payload.sourceInboundCode).isEqualTo("IB-RO-1")
        assertThat(payload.warehouseCode).isEqualTo("WH-1")
        assertThat(payload.adjustmentType).isEqualTo(CostAdjustmentType.BLUE_SUPPLEMENT)
        assertThat(payload.snapshotMode).isEqualTo(CostAdjustmentMode.PROSPECTIVE_CURRENT)
        assertThat(payload.deltaQty).isEqualTo(0)
        assertThat(payload.reasonCode).isEqualTo("PURCHASE_EXTRA_COST")
        assertThat(payload.reasonDetail).isEqualTo("分摊")
        assertThat(payload.operatorId).isEqualTo("U-1")
    }
}
