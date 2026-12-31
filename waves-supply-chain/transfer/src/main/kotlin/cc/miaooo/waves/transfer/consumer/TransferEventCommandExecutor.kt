package cc.miaooo.waves.transfer.consumer

import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.enum.TransferPlanStatus
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.ConfirmPartialRequest
import cc.miaooo.waves.transfer.entity.TransferOrder
import cc.miaooo.waves.transfer.repository.TransferFulfillmentRepository
import cc.miaooo.waves.transfer.repository.TransferOrderRepository
import cc.miaooo.waves.transfer.repository.TransferPlanRepository
import cc.miaooo.waves.transfer.service.DomainEventPublisherSupport
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * 调拨自域事件事务命令执行器。
 * 拆出独立 Spring Bean 承载 `@Transactional`，避免消费者内部 `this.` 自调用绕过 AOP 代理，
 * 保证 `db` profile 下读取/更新惰性集合（如 [TransferOrder.items]）全程位于有效 Hibernate Session 内。
 */
@Component
class TransferEventCommandExecutor(
    private val transferPlanRepository: TransferPlanRepository,
    private val transferOrderRepository: TransferOrderRepository,
    private val transferFulfillmentRepository: TransferFulfillmentRepository,
    private val inventoryFeignClient: InventoryFeignClient,
    private val eventPublisher: EventPublisher,
) {

    private val log = LoggerFactory.getLogger(TransferEventCommandExecutor::class.java)

    /** 推进调拨计划至 PERFORMING（DRAFT 状态或不存在时跳过）。 */
    @Transactional
    fun startPlanPerforming(planCode: String) {
        val plan = transferPlanRepository.findByCode(planCode)
        if (plan == null) {
            log.warn("TransferOrderConfirmed 消费：计划不存在，跳过: planCode={}", planCode)
            return
        }
        if (plan.status == TransferPlanStatus.DRAFT) {
            log.warn("TransferOrderConfirmed 消费：计划仍为 DRAFT，跳过推进: planCode={}", planCode)
            return
        }
        plan.startPerforming()
        transferPlanRepository.save(plan)
    }

    /** 在独立事务内加载单据聚合、执行命令并注册提交后领域事件。 */
    @Transactional
    fun runOrderCommand(code: String, command: (TransferOrder) -> Unit) {
        val order = transferOrderRepository.findByCode(code) ?: return
        try {
            command(order)
        } catch (e: BusinessException) {
            // 状态守卫类失败 = 事件重投/乱序下的已完成动作，幂等跳过；其余上抛重试
            log.warn("调拨单事件命令幂等跳过: order={}, {}", code, e.message)
            return
        }
        val saved = transferOrderRepository.save(order)
        DomainEventPublisherSupport.publishDomainEvents(saved, eventPublisher)
    }

    /**
     * 回写交运流水并按本批归集数量部分确认关联出库单（扣减源仓 lockedQty）；
     * 若幂等跳过则不重复触发远端扣减，远端失败不吞异常以触发事务回滚与 Kafka 重试。
     */
    @Transactional
    fun applyOrderDispatched(
        code: String,
        shipmentCode: String,
        items: List<SkuQty>,
        allDispatched: Boolean,
    ) {
        val order = transferOrderRepository.findByCode(code) ?: return
        val applied = try {
            order.applyDispatched(shipmentCode, items, allDispatched)
        } catch (e: BusinessException) {
            log.warn("调拨单事件命令幂等跳过: order={}, {}", code, e.message)
            return
        }
        if (!applied) return

        order.outboundOrderCode?.takeIf { it.isNotBlank() }?.let { outboundOrderCode ->
            val merged = items.groupBy { it.skuCode }
                .map { (sku, list) -> SkuQty(sku, list.sumOf { it.quantity }) }
            inventoryFeignClient.confirmPartialOutboundOrder(
                outboundOrderCode,
                ConfirmPartialRequest(
                    items = merged,
                    shipmentCode = shipmentCode,
                    destinationWarehouseCode = order.toWarehouseCode,
                ),
            ).unwrapOrThrow()
        }

        val saved = transferOrderRepository.save(order)
        DomainEventPublisherSupport.publishDomainEvents(saved, eventPublisher)
    }

    /** 评估成员调拨单取消后的履约级联取消并提交后发布事件。 */
    @Transactional
    fun evaluateFulfillmentCancellation(fulfillmentCode: String, cancelledOrderCode: String) {
        val fulfillment = transferFulfillmentRepository.findByCode(fulfillmentCode) ?: return
        val activeMembers = transferOrderRepository
            .findActiveByFulfillmentCode(fulfillmentCode)
            .map { it.transferOrderCode }
            .filter { it != cancelledOrderCode }
        if (fulfillment.evaluateCancellation(activeMembers)) {
            val saved = transferFulfillmentRepository.save(fulfillment)
            DomainEventPublisherSupport.publishDomainEvents(saved, eventPublisher)
        }
    }
}
