package cc.miaooo.waves.purchase.consumer

import cc.miaooo.waves.common.event.SourcingDraftImported
import cc.miaooo.waves.purchase.service.SkuSupplierService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 1688 采集草稿入库事件消费者：
 * 幂等创建/复用供应商并建立 `SkuSupplier` 货源绑定。
 */
@Component
class SourcingDraftImportedConsumer(
    private val skuSupplierService: SkuSupplierService,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(topics = ["SourcingDraftImported"], groupId = GROUP_ID)
    fun onSourcingDraftImported(event: SourcingDraftImported) {
        log.info(
            "消费 SourcingDraftImported 事件: eventId={}, draftCode={}, spuCode={}, skuCount={}",
            event.eventId, event.payload.draftCode, event.payload.spuCode, event.payload.skus.size,
        )
        skuSupplierService.syncFromSourcingImported(event.payload)
    }

    companion object {
        const val GROUP_ID = "waves-purchase"
    }
}
