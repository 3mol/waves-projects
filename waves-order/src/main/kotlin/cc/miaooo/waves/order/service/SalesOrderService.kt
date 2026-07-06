package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.SalesOrderReceivableRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.order.dto.CreateSalesOrderRequest
import cc.miaooo.waves.order.dto.SalesOrderItemResponse
import cc.miaooo.waves.order.dto.SalesOrderResponse
import cc.miaooo.waves.order.entity.SalesOrder
import cc.miaooo.waves.order.entity.SalesOrderItem
import cc.miaooo.waves.order.repository.SalesOrderRepository
import feign.FeignException
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import java.math.BigDecimal

@Service
class SalesOrderService(
    private val salesOrderRepository: SalesOrderRepository,
    private val goodsFeignClient: GoodsFeignClient,
    @Lazy private val fulfillmentOrderService: FulfillmentOrderService,
    private val eventPublisher: EventPublisher,
) {

    private val log = LoggerFactory.getLogger(SalesOrderService::class.java)

    fun create(request: CreateSalesOrderRequest): SalesOrderResponse {
        if (salesOrderRepository.existsByCode(request.salesOrderCode)) {
            throw BusinessException(
                BusinessException.SALES_ORDER_CODE_DUPLICATE,
                "销售订单编码已存在: ${request.salesOrderCode}"
            )
        }

        validateSkus(request.items.map { it.skuCode }.toSet())

        val order = SalesOrder().apply {
            salesOrderCode = request.salesOrderCode
            platformOrderNo = request.platformOrderNo
            salesPlatform = request.salesPlatform
            status = SalesOrderStatus.PENDING
            items = request.items.map {
                SalesOrderItem(
                    skuCode = it.skuCode,
                    goodsId = it.goodsId,
                    quantity = it.quantity,
                    unitPrice = it.unitPrice
                )
            }.toMutableList()
            totalAmount = request.items.fold(BigDecimal.ZERO) { acc, i ->
                acc + i.unitPrice.multiply(BigDecimal(i.quantity))
            }
        }
        salesOrderRepository.save(order)
        return toResponse(order)
    }

    /**
     * 幂等创建：若 `salesOrderCode` 已存在直接返回现有订单，否则走 [create]。
     *
     * 专供 [cc.miaooo.waves.order.consumer.PlatformOrderConsumer] 使用——Kafka 重投递
     * 同一条 `PlatformOrderReceived` 事件不会重复创建订单。
     *
     * REST API 仍走 [create]（保留重复编码抛 `SALES_ORDER_CODE_DUPLICATE` 的语义），
     * 此方法不暴露为 HTTP 端点。
     */
    fun createIfAbsent(request: CreateSalesOrderRequest): SalesOrderResponse {
        findByCode(request.salesOrderCode)?.let { return toResponse(it) }
        return create(request)
    }

    fun getByCode(code: String): SalesOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.SALES_ORDER_NOT_FOUND, "销售订单不存在: $code")
        return toResponse(order)
    }

    fun list(): List<SalesOrderResponse> {
        return salesOrderRepository.findAll().map { toResponse(it) }
    }

    fun confirm(code: String): SalesOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.SALES_ORDER_NOT_FOUND, "销售订单不存在: $code")
        if (order.status != SalesOrderStatus.PENDING) {
            throw BusinessException(
                BusinessException.SALES_ORDER_STATUS_INVALID,
                "仅PENDING状态可确认，当前状态: ${order.status}"
            )
        }
        order.status = SalesOrderStatus.CONFIRMED
        return toResponse(order)
    }

    fun cancel(code: String): SalesOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.SALES_ORDER_NOT_FOUND, "销售订单不存在: $code")
        if (order.status == SalesOrderStatus.SHIPPED ||
            order.status == SalesOrderStatus.COMPLETED ||
            order.status == SalesOrderStatus.CANCELLED
        ) {
            throw BusinessException(
                BusinessException.SALES_ORDER_STATUS_INVALID,
                "当前状态不可取消: ${order.status}"
            )
        }
        // Cascade-cancel any non-shipped fulfillments (releases locked stock)
        fulfillmentOrderService.findBySalesOrderCode(code)
            .filter { it.status != cc.miaooo.waves.common.enum.FulfillmentStatus.SHIPPED &&
                it.status != cc.miaooo.waves.common.enum.FulfillmentStatus.CANCELLED }
            .forEach { fulfillmentOrderService.cancel(it.fulfillmentOrderCode) }

        order.status = SalesOrderStatus.CANCELLED
        return toResponse(order)
    }

    fun findByCode(code: String): SalesOrder? = salesOrderRepository.findByCode(code)

    /** Recompute SO status based on its fulfillments' statuses. Called by FulfillmentOrderService. */
    fun refreshStatus(code: String) {
        val order = findByCode(code) ?: return
        val fulfillments = fulfillmentOrderService.findBySalesOrderCode(code)
        if (fulfillments.isEmpty()) return
        val previousStatus = order.status
        if (fulfillments.all { it.status == cc.miaooo.waves.common.enum.FulfillmentStatus.SHIPPED }) {
            order.status = SalesOrderStatus.SHIPPED
        } else if (fulfillments.any {
                it.status == cc.miaooo.waves.common.enum.FulfillmentStatus.PENDING ||
                it.status == cc.miaooo.waves.common.enum.FulfillmentStatus.PICKING ||
                it.status == cc.miaooo.waves.common.enum.FulfillmentStatus.PACKED
            }) {
            order.status = SalesOrderStatus.FULFILLING
        } else if (fulfillments.none {
                it.status != cc.miaooo.waves.common.enum.FulfillmentStatus.CANCELLED
            }) {
            // All fulfilments cancelled — revert to CONFIRMED so a new fulfilment can be created
            order.status = SalesOrderStatus.CONFIRMED
        }

        // Fire settlement item when transitioning into SHIPPED
        if (previousStatus != SalesOrderStatus.SHIPPED && order.status == SalesOrderStatus.SHIPPED) {
            generateReceivableItem(order)
        }
    }

    private fun generateReceivableItem(order: SalesOrder) {
        try {
            val payload = SettlementItemPayload(
                itemCode = "SI-SO-${order.salesOrderCode}",
                direction = SettlementDirection.RECEIVABLE,
                counterpartyType = CounterpartyType.CUSTOMER,
                counterpartyCode = order.platformOrderNo,
                sourceType = SettlementSourceType.SALES_ORDER,
                sourceCode = order.salesOrderCode,
                amount = order.totalAmount,
                remark = "销售订单发货自动生成应收: ${order.salesOrderCode}",
            )
            eventPublisher.publish(SalesOrderReceivableRequested(order.salesOrderCode, payload))
        } catch (e: Exception) {
            log.warn("发布销售订单应收事件失败（不影响主流程）: SO=${order.salesOrderCode}, ${e.message}")
        }
    }

    private fun validateSkus(skuCodes: Set<String>) {
        if (skuCodes.isEmpty()) return
        try {
            val response = goodsFeignClient.listSkus()
            val data = response.data ?: emptyList()
            val existing = data.map { it.skuCode }.toSet()
            val missing = skuCodes - existing
            if (missing.isNotEmpty()) {
                throw BusinessException(
                    BusinessException.GOODS_NOT_FOUND,
                    "SKU不存在: ${missing.joinToString(", ")}"
                )
            }
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.GOODS_NOT_FOUND,
                "调用 goods 服务校验SKU失败: ${e.message}"
            )
        }
    }

    fun toResponse(order: SalesOrder): SalesOrderResponse {
        return SalesOrderResponse(
            id = order.id,
            salesOrderCode = order.salesOrderCode,
            platformOrderNo = order.platformOrderNo,
            salesPlatform = order.salesPlatform,
            status = order.status,
            totalAmount = order.totalAmount,
            items = order.items.map {
                SalesOrderItemResponse(
                    skuCode = it.skuCode,
                    goodsId = it.goodsId,
                    quantity = it.quantity,
                    unitPrice = it.unitPrice
                )
            }
        )
    }
}
