package cc.miaooo.waves.inventory.consumer

import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostSnapshotAllocationStrategy
import cc.miaooo.waves.common.event.PurchaseCostAdjusted
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.dto.BlueCostAdjustmentRequest
import cc.miaooo.waves.inventory.dto.RedReversalRequest
import cc.miaooo.waves.inventory.repository.InventoryCostAdjustmentRepository
import cc.miaooo.waves.inventory.repository.InventoryCostLedgerRepository
import cc.miaooo.waves.inventory.service.InventoryCostAdjustmentService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 采购事后价差调账与费用红冲消费者：
 * 幂等消化 `PurchaseCostAdjusted` 事件，驱动存货红冲 / 蓝减 / 蓝补。
 */
@Component
class PurchaseCostAdjustedConsumer(
    private val adjustmentRepository: InventoryCostAdjustmentRepository,
    private val ledgerRepository: InventoryCostLedgerRepository,
    private val adjustmentService: InventoryCostAdjustmentService,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(topics = ["PurchaseCostAdjusted"], groupId = GROUP_ID)
    fun onPurchaseCostAdjusted(event: PurchaseCostAdjusted) {
        val payload = event.payload
        if (adjustmentRepository.findByAdjustmentCode(payload.adjustmentCode) != null) {
            log.info("采购成本调账已处理，幂等跳过重复事件: adjustmentCode={}", payload.adjustmentCode)
            return
        }

        val matchingLedgers = ledgerRepository.findBySourceDocCodeAndWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc(
            sourceDocCode = payload.sourceInboundCode,
            warehouseCode = payload.warehouseCode,
            skuCode = payload.skuCode,
        )
        val targetLedger = matchingLedgers.firstOrNull { it.qtyDelta > 0 }

        when (payload.adjustmentType) {
            CostAdjustmentType.RED_REVERSAL -> {
                val targetId = targetLedger?.id ?: throw BusinessException(
                    BusinessException.COST_LEDGER_NOT_FOUND,
                    "未找到待红冲的采购入库成本凭证: inbound=${payload.sourceInboundCode}, wh=${payload.warehouseCode}, sku=${payload.skuCode}",
                )
                val reverseQty = kotlin.math.abs(payload.deltaQty).takeIf { it > 0 }
                adjustmentService.applyRedReversal(
                    request = RedReversalRequest(
                        adjustmentCode = payload.adjustmentCode,
                        targetLedgerId = targetId,
                        reverseQty = reverseQty,
                        mode = payload.snapshotMode,
                        allocationStrategy = CostSnapshotAllocationStrategy.PROPORTIONAL_ON_HAND,
                        originalBatchQty = payload.originalBatchQty,
                        sourceDocType = "PURCHASE_PRICE_ADJUSTMENT",
                        sourceDocCode = payload.adjustmentCode,
                        reasonCode = payload.reasonCode,
                        reasonDetail = payload.reasonDetail,
                    ),
                    operatorIdOverride = payload.operatorId,
                )
            }

            CostAdjustmentType.BLUE_DEDUCTION,
            CostAdjustmentType.BLUE_SUPPLEMENT,
            -> {
                adjustmentService.applyBlueAdjustment(
                    request = BlueCostAdjustmentRequest(
                        adjustmentCode = payload.adjustmentCode,
                        warehouseCode = payload.warehouseCode,
                        skuCode = payload.skuCode,
                        adjustmentType = payload.adjustmentType,
                        deltaCostBase = payload.deltaCostBase,
                        mode = payload.snapshotMode,
                        allocationStrategy = CostSnapshotAllocationStrategy.PROPORTIONAL_ON_HAND,
                        targetLedgerId = targetLedger?.id,
                        originalBatchQty = payload.originalBatchQty,
                        sourceDocType = "PURCHASE_PRICE_ADJUSTMENT",
                        sourceDocCode = payload.adjustmentCode,
                        reasonCode = payload.reasonCode,
                        reasonDetail = payload.reasonDetail,
                    ),
                    operatorIdOverride = payload.operatorId,
                )
            }

            CostAdjustmentType.MANUAL_REVALUATION -> {
                throw BusinessException(
                    BusinessException.COST_ADJUSTMENT_INVALID,
                    "PurchaseCostAdjusted 不支持 MANUAL_REVALUATION: adjustmentCode=${payload.adjustmentCode}",
                )
            }
        }
    }

    private companion object {
        const val GROUP_ID = "waves-inventory"
    }
}
