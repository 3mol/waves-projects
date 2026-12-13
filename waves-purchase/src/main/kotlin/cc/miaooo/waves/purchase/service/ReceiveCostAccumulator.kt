package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.event.PurchaseCostAdjusted
import cc.miaooo.waves.common.event.PurchaseCostAdjustedPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import java.math.BigDecimal

/** 存货成本调整事件的来源单据信息（费用单或调账单），同一来源下的所有调整共用。 */
data class CostAdjustmentSource(
    /** 来源单据编码，写入事件的 adjustmentCode。 */
    val documentCode: String,
    val purchaseOrderCode: String,
    val adjustmentType: CostAdjustmentType,
    val reasonCode: String,
    val reasonDetail: String,
    val operatorId: String,
)

/**
 * 一张收货单上单个 SKU 的附加费增量（尚未发布的存货成本调整）。
 * 同一收货单同一 SKU 只产生一条事件，Kafka Key 为 `$warehouseCode:$skuCode`。
 */
internal class ReceiveCostAdjustment(
    val receiveOrderCode: String,
    val skuCode: String,
    private val warehouseCode: String,

    /** 该 SKU 在收货单上的实收数量（事件的 originalBatchQty）。 */
    private val originalBatchQty: Int,
    private var delta: BigDecimal,
) {

    val deltaCostBase: BigDecimal get() = delta

    fun addDelta(amount: BigDecimal) {
        delta = delta.add(amount)
    }

    fun toEvent(source: CostAdjustmentSource): PurchaseCostAdjusted = PurchaseCostAdjusted(
        aggregateId = "$warehouseCode:$skuCode",
        payload = PurchaseCostAdjustedPayload(
            adjustmentCode = source.documentCode,
            purchaseOrderCode = source.purchaseOrderCode,
            receiveOrderCode = receiveOrderCode,
            sourceInboundCode = "IB-$receiveOrderCode",
            warehouseCode = warehouseCode,
            skuCode = skuCode,
            adjustmentType = source.adjustmentType,
            // 附加费过账/红冲一律按当期即时重算修改存货价格快照
            snapshotMode = CostAdjustmentMode.PROSPECTIVE_CURRENT,
            originalBatchQty = originalBatchQty,
            deltaQty = 0,
            deltaCostBase = delta,
            reasonCode = source.reasonCode,
            reasonDetail = source.reasonDetail,
            operatorId = source.operatorId,
        ),
    )
}

/**
 * 收货单行成本累计器：把附加费增量（正为补录、负为红冲）记到已确认收货单的行成本上，
 * 并按「收货单 + SKU」归并为一条存货成本调整。
 *
 * 附加费只调金额、不调数量：`unitExtraCostBase` / `unitLandedCostBase` / `totalCostBase` 同步更新，
 * 使收货单行成本始终与已摊到库存上的到仓成本一致。
 */
internal class ReceiveCostAccumulator {

    private val adjustments = mutableListOf<ReceiveCostAdjustment>()
    private val touchedOrders = LinkedHashMap<String, ReceiveOrder>()

    /** 被调整过成本的收货单（按首次触达顺序），供调用方显式落盘触发乐观锁。 */
    val receiveOrders: List<ReceiveOrder> get() = touchedOrders.values.toList()

    /**
     * 在 [receiveOrder] 上为 [skuCode] 记一笔附加费增量 [delta]（本位币，可正可负）。
     * 同一 SKU 在收货单上有多行时按行数量分摊该增量。
     */
    fun record(receiveOrder: ReceiveOrder, skuCode: String, delta: BigDecimal) {
        val lines = receiveOrder.items.filter { it.skuCode == skuCode }
        if (lines.isEmpty()) {
            throw BusinessException(
                BusinessException.RO_NOT_FOUND,
                "收货单行不存在: RO=${receiveOrder.receiveOrderCode}, SKU=$skuCode",
            )
        }
        val shares = PurchaseCostAllocator.allocate(
            delta,
            CostAllocationMethod.BY_QUANTITY,
            lines.map { line -> CostAllocationLine(skuCode, line.quantity, PurchaseCostCalculator.ZERO_AMOUNT) },
        )
        for ((line, share) in lines.zip(shares)) {
            PurchaseCostCalculator.addExtraCost(line, share.allocatedAmountBase)
        }
        val existing = adjustments.firstOrNull {
            it.receiveOrderCode == receiveOrder.receiveOrderCode && it.skuCode == skuCode
        }
        if (existing == null) {
            adjustments += ReceiveCostAdjustment(
                receiveOrderCode = receiveOrder.receiveOrderCode,
                warehouseCode = receiveOrder.warehouseCode,
                skuCode = skuCode,
                originalBatchQty = lines.sumOf { it.quantity },
                delta = delta,
            )
        } else {
            existing.addDelta(delta)
        }
        touchedOrders[receiveOrder.receiveOrderCode] = receiveOrder
    }

    /** 生成待发布的存货成本调整事件；增量合计为 0 的 SKU 不发事件。 */
    fun toEvents(source: CostAdjustmentSource): List<PurchaseCostAdjusted> {
        val events = mutableListOf<PurchaseCostAdjusted>()
        for (adjustment in adjustments) {
            if (adjustment.deltaCostBase.signum() != 0) {
                events += adjustment.toEvent(source)
            }
        }
        return events
    }
}
