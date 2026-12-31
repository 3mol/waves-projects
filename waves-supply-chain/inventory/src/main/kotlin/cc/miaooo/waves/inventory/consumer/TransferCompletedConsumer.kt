package cc.miaooo.waves.inventory.consumer

import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import cc.miaooo.waves.inventory.repository.TransferInTransitCostRepository
import cc.miaooo.waves.inventory.service.InventoryCostCommandHandler
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 调拨完结对账消费者：校验该调拨单下所有 `transfer_in_transit_cost` 记录均已转为 `CAPITALIZED`，
 * 发现滞留 `IN_TRANSIT` 记录时记录告警日志并递增观测指标。
 */
@Component
class TransferCompletedConsumer(
    private val transitCostRepository: TransferInTransitCostRepository,
    private val inventoryCostCommandHandler: InventoryCostCommandHandler,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(topics = ["TransferCompleted"], groupId = GROUP_ID)
    fun onTransferCompleted(event: TransferCompleted) {
        val transferOrderCode = event.payload.transferOrderCode
        val stranded = transitCostRepository.findByTransferOrderCodeAndStatus(
            transferOrderCode,
            TransferTransitCostStatus.IN_TRANSIT,
        )
        if (stranded.isNotEmpty()) {
            val skus = stranded.map { "${it.shipmentCode}:${it.skuCode}" }
            log.warn(
                "调拨单已完结但仍存在未核销在途成本: transferOrderCode={}, count={}, items={}",
                transferOrderCode,
                stranded.size,
                skus.joinToString(","),
            )
            inventoryCostCommandHandler.recordStrandedTransitMetric(transferOrderCode, stranded.size)
        }
    }

    private companion object {
        const val GROUP_ID = "waves-inventory"
    }
}
