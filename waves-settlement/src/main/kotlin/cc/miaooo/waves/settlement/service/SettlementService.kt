package cc.miaooo.waves.settlement.service

import cc.miaooo.waves.common.enum.OrderStatus
import cc.miaooo.waves.common.enum.SettlementStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.settlement.dto.CreateSettlementRequest
import cc.miaooo.waves.settlement.dto.SettlementDetailResponse
import cc.miaooo.waves.settlement.dto.SettlementResponse
import cc.miaooo.waves.settlement.entity.Settlement
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.web.client.RestTemplate
import java.math.BigDecimal
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class SettlementService {

    @Value("\${order.service.url:http://localhost:8082}")
    private lateinit var orderServiceUrl: String

    private val settlementMap = ConcurrentHashMap<Long, Settlement>()
    private val idGenerator = AtomicLong(1)

    fun createSettlement(request: CreateSettlementRequest): SettlementResponse {
        // 调用 order 服务获取订单信息
        val orderResponse = getOrderFromOrderService(request.orderId)

        // 检查订单状态是否已完成
        if (orderResponse.status != OrderStatus.COMPLETED) {
            throw BusinessException(
                BusinessException.INVALID_ORDER_STATUS,
                "订单状态异常，只有已完成的订单才能结算，当前状态: ${orderResponse.status}"
            )
        }

        // 创建结算记录
        val settlement = Settlement().apply {
            id = idGenerator.getAndIncrement()
            orderId = request.orderId
            orderNo = "ORDER-${request.orderId}"
            amount = orderResponse.totalPrice
            status = SettlementStatus.PENDING
        }
        settlementMap[settlement.id!!] = settlement

        return toResponse(settlement)
    }

    fun getSettlementById(id: Long): SettlementResponse {
        val settlement = settlementMap[id] ?: throw BusinessException(
            BusinessException.SETTLEMENT_NOT_FOUND,
            "结算记录不存在: $id"
        )
        return toResponse(settlement)
    }

    fun getSettlementDetail(id: Long): SettlementDetailResponse {
        val settlement = settlementMap[id] ?: throw BusinessException(
            BusinessException.SETTLEMENT_NOT_FOUND,
            "结算记录不存在: $id"
        )
        return toDetailResponse(settlement)
    }

    fun listSettlements(): List<SettlementResponse> {
        return settlementMap.values.map { toResponse(it) }
    }

    fun settleSettlement(id: Long): SettlementResponse {
        val settlement = settlementMap[id] ?: throw BusinessException(
            BusinessException.SETTLEMENT_NOT_FOUND,
            "结算记录不存在: $id"
        )

        if (settlement.status != SettlementStatus.PENDING) {
            throw BusinessException(
                BusinessException.SETTLEMENT_NOT_FOUND,
                "结算状态异常，当前状态: ${settlement.status}"
            )
        }

        settlement.status = SettlementStatus.SETTLED
        return toResponse(settlement)
    }

    private fun getOrderFromOrderService(orderId: Long): OrderResponse {
        val restTemplate = RestTemplate()
        val url = "$orderServiceUrl/api/orders/$orderId"
        try {
            val response = restTemplate.getForObject(url, Map::class.java)
            val data = response?.get("data") as? Map<*, *>
            return OrderResponse(
                id = (data?.get("id") as? Number)?.toLong() ?: 0,
                totalPrice = BigDecimal(data?.get("totalPrice").toString()),
                status = OrderStatus.valueOf(data?.get("status") as? String ?: "PENDING")
            )
        } catch (e: Exception) {
            throw BusinessException(
                BusinessException.ORDER_NOT_FOUND,
                "调用 order 服务失败: ${e.message}"
            )
        }
    }

    private data class OrderResponse(
        val id: Long,
        val totalPrice: BigDecimal,
        val status: OrderStatus
    )

    private fun toResponse(settlement: Settlement): SettlementResponse {
        return SettlementResponse(
            id = settlement.id!!,
            orderId = settlement.orderId,
            orderNo = settlement.orderNo,
            amount = settlement.amount,
            status = settlement.status,
            userId = settlement.userId
        )
    }

    private fun toDetailResponse(settlement: Settlement): SettlementDetailResponse {
        return SettlementDetailResponse(
            id = settlement.id!!,
            orderId = settlement.orderId,
            orderNo = settlement.orderNo,
            amount = settlement.amount,
            status = settlement.status,
            userId = settlement.userId,
            createdAt = settlement.createdAt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
            updatedAt = settlement.updatedAt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        )
    }
}
