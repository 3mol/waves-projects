package cc.miaooo.waves.transfer.consumer

import cc.miaooo.waves.common.event.TransferOrderConfirmed
import cc.miaooo.waves.transfer.repository.TransferPlanRepository
import cc.miaooo.waves.transfer.service.AggregateLockRegistry
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 自域领域事件消费器（主文档 §5.3：同服务跨聚合联动也走 Kafka，单一机制）。
 * 幂等靠聚合状态守卫：startPerforming 已 PERFORMING 跳过，at-least-once 重投安全。
 */
@Component
class TransferDomainEventConsumer(
    private val transferPlanRepository: TransferPlanRepository,
    private val aggregateLockRegistry: AggregateLockRegistry,
) {

    private val log = LoggerFactory.getLogger(TransferDomainEventConsumer::class.java)

    @KafkaListener(topics = ["TransferOrderConfirmed"], groupId = GROUP_ID)
    fun onOrderConfirmed(event: TransferOrderConfirmed) {
        val planCode = event.payload.transferPlanCode
        aggregateLockRegistry.withCodeLock(planCode) {
            val plan = transferPlanRepository.findByCode(planCode)
            if (plan == null) {
                // 调拨单 confirm 时计划必然存在；此处仅防御性告警（不吞异常进重试死循环）
                log.warn("TransferOrderConfirmed 消费：计划不存在，跳过: planCode={}", planCode)
                return@withCodeLock
            }
            if (plan.status == cc.miaooo.waves.common.enum.TransferPlanStatus.DRAFT) {
                // confirm 前置守卫已保证 SUBMITTED/PERFORMING；DRAFT 为异常态，告警跳过
                log.warn("TransferOrderConfirmed 消费：计划仍为 DRAFT，跳过推进: planCode={}", planCode)
                return@withCodeLock
            }
            plan.startPerforming()
            transferPlanRepository.save(plan)
        }
    }

    private companion object {
        const val GROUP_ID = "waves-transfer"
    }
}
