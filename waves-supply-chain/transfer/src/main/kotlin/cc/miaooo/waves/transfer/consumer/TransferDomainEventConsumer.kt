package cc.miaooo.waves.transfer.consumer

import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.event.TransferFulfillmentCancelled
import cc.miaooo.waves.common.event.TransferFulfillmentCreated
import cc.miaooo.waves.common.event.TransferFulfillmentDelivered
import cc.miaooo.waves.common.event.TransferFulfillmentDispatched
import cc.miaooo.waves.common.event.TransferFulfillmentMemberAdded
import cc.miaooo.waves.common.event.TransferFulfillmentPacked
import cc.miaooo.waves.common.event.TransferFulfillmentTransported
import cc.miaooo.waves.common.event.TransferOrderCancelled
import cc.miaooo.waves.common.event.TransferOrderConfirmed
import cc.miaooo.waves.transfer.entity.TransferOrder
import cc.miaooo.waves.transfer.repository.TransferOrderRepository
import cc.miaooo.waves.transfer.service.AggregateLockRegistry
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

/**
 * 自域领域事件消费器（主文档 §5.3：同服务跨聚合联动走 Kafka，单一机制）。
 * 每个 handler 只写一个聚合实例（C1-1）——逐单循环时每单经 [TransferEventCommandExecutor] 调用独立事务方法。
 * 全部幂等：状态守卫 / 编码判重 / 数量流水 (kind, sourceRef) 唯一键。
 */
@Component
class TransferDomainEventConsumer @Autowired constructor(
    private val transferOrderRepository: TransferOrderRepository,
    private val aggregateLockRegistry: AggregateLockRegistry,
    private val commandExecutor: TransferEventCommandExecutor,
    private val meterRegistry: MeterRegistry? = null,
) {

    constructor(
        transferOrderRepository: TransferOrderRepository,
        aggregateLockRegistry: AggregateLockRegistry,
        commandExecutor: TransferEventCommandExecutor,
    ) : this(transferOrderRepository, aggregateLockRegistry, commandExecutor, null)

    private val log = LoggerFactory.getLogger(TransferDomainEventConsumer::class.java)

    // ———— 调拨单 → 计划 ————

    @KafkaListener(topics = ["TransferOrderConfirmed"], groupId = GROUP_ID)
    fun onOrderConfirmed(event: TransferOrderConfirmed) {
        val planCode = event.payload.transferPlanCode
        aggregateLockRegistry.withCodeLock(planCode) {
            commandExecutor.startPlanPerforming(planCode)
        }
    }

    // ———— 履约 → 调拨单（挂接/推进/回写） ————

    @KafkaListener(topics = ["TransferFulfillmentCreated"], groupId = GROUP_ID)
    fun onFulfillmentCreated(event: TransferFulfillmentCreated) {
        event.payload.memberOrderCodes.forEach { orderCode ->
            try {
                joinOrder(orderCode, event.payload.fulfillmentCode, warehouseProcessing = false)
            } catch (e: Exception) {
                // C1-4：挂接失败（已取消/已挂他单）不回滚履约，逐单告警留差异记录
                log.error(
                    "TransferFulfillmentCreated 消费：成员挂接失败 fulfillment={}, order={}",
                    event.payload.fulfillmentCode, orderCode, e,
                )
                meterRegistry?.counter("waves.transfer.fulfillment.member.join.failure")?.increment()
            }
        }
    }

    @KafkaListener(topics = ["TransferFulfillmentMemberAdded"], groupId = GROUP_ID)
    fun onFulfillmentMemberAdded(event: TransferFulfillmentMemberAdded) {
        try {
            joinOrder(
                event.payload.transferOrderCode,
                event.payload.fulfillmentCode,
                warehouseProcessing = event.payload.warehouseProcessing,
            )
        } catch (e: Exception) {
            log.error(
                "TransferFulfillmentMemberAdded 消费：成员挂接失败 fulfillment={}, order={}",
                event.payload.fulfillmentCode, event.payload.transferOrderCode, e,
            )
            meterRegistry?.counter("waves.transfer.fulfillment.member.join.failure")?.increment()
        }
    }

    @KafkaListener(topics = ["TransferFulfillmentDispatched"], groupId = GROUP_ID)
    fun onFulfillmentDispatched(event: TransferFulfillmentDispatched) {
        val fulfillmentCode = event.payload.fulfillmentCode
        transferOrderRepository.findActiveByFulfillmentCode(fulfillmentCode).forEach { order ->
            runOrderCommand(order.transferOrderCode) { it.enterWarehouseProcessing() }
        }
    }

    @KafkaListener(topics = ["TransferFulfillmentPacked"], groupId = GROUP_ID)
    fun onFulfillmentPacked(event: TransferFulfillmentPacked) {
        transferOrderRepository.findActiveByFulfillmentCode(event.payload.fulfillmentCode).forEach { order ->
            runOrderCommand(order.transferOrderCode) { it.markPacked() }
        }
    }

    @KafkaListener(topics = ["TransferFulfillmentTransported"], groupId = GROUP_ID)
    fun onFulfillmentTransported(event: TransferFulfillmentTransported) {
        event.payload.orders.forEach { orderSnapshot ->
            aggregateLockRegistry.withCodeLock(orderSnapshot.transferOrderCode) {
                commandExecutor.applyOrderDispatched(
                    code = orderSnapshot.transferOrderCode,
                    shipmentCode = event.payload.shipmentCode,
                    items = orderSnapshot.items.map { s -> SkuQty(s.skuCode, s.quantity) },
                    allDispatched = orderSnapshot.allDispatched,
                )
            }
        }
    }

    @KafkaListener(topics = ["TransferFulfillmentDelivered"], groupId = GROUP_ID)
    fun onFulfillmentDelivered(event: TransferFulfillmentDelivered) {
        event.payload.orders.forEach { orderSnapshot ->
            runOrderCommand(orderSnapshot.transferOrderCode) {
                it.applyDelivered(
                    event.payload.shipmentCode,
                    orderSnapshot.items.map { s -> SkuQty(s.skuCode, s.quantity) },
                    orderSnapshot.allDelivered,
                )
            }
        }
    }

    @KafkaListener(topics = ["TransferFulfillmentCancelled"], groupId = GROUP_ID)
    fun onFulfillmentCancelled(event: TransferFulfillmentCancelled) {
        transferOrderRepository.findActiveByFulfillmentCode(event.payload.fulfillmentCode).forEach { order ->
            runOrderCommand(order.transferOrderCode) { it.leaveFulfillment() }
        }
    }

    // ———— 调拨单取消 → 履约评估（级联） ————

    @KafkaListener(topics = ["TransferOrderCancelled"], groupId = GROUP_ID)
    fun onOrderCancelled(event: TransferOrderCancelled) {
        val orderCode = event.payload.transferOrderCode
        // 成员关系双真相：按调拨单侧 fulfillmentCode 定位（实时挂接）
        val order = transferOrderRepository.findByCode(orderCode) ?: return
        val fulfillmentCode = order.fulfillmentCode ?: return
        aggregateLockRegistry.withCodeLock(fulfillmentCode) {
            commandExecutor.evaluateFulfillmentCancellation(fulfillmentCode, orderCode)
        }
    }

    // ———— 内部 ————

    private fun joinOrder(orderCode: String, fulfillmentCode: String, warehouseProcessing: Boolean) {
        runOrderCommand(orderCode) {
            it.joinFulfillment(fulfillmentCode)
            if (warehouseProcessing) it.enterWarehouseProcessing()
        }
    }

    private fun runOrderCommand(code: String, command: (TransferOrder) -> Unit) {
        aggregateLockRegistry.withCodeLock(code) {
            commandExecutor.runOrderCommand(code, command)
        }
    }

    private companion object {
        const val GROUP_ID = "waves-transfer"
    }
}
