package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.enum.OrderStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.order.dto.CreateOrderRequest
import cc.miaooo.waves.order.dto.OrderDetailResponse
import cc.miaooo.waves.order.dto.OrderResponse
import cc.miaooo.waves.order.entity.Order
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.web.client.RestTemplate
import java.math.BigDecimal
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class OrderService {

    @Value("\${goods.service.url:http://localhost:8081}")
    private lateinit var goodsServiceUrl: String

    private val orderMap = ConcurrentHashMap<Long, Order>()
    private val idGenerator = AtomicLong(1)

    fun createOrder(request: CreateOrderRequest): OrderResponse {
        // 调用 goods 服务获取商品信息
        val goodsResponse = getGoodsFromGoodsService(request.goodsId)

        // 扣减库存
        reduceStock(request.goodsId, request.quantity)

        // 创建订单
        val order = Order().apply {
            id = idGenerator.getAndIncrement()
            goodsId = request.goodsId
            goodsName = goodsResponse.name
            quantity = request.quantity
            unitPrice = goodsResponse.price
            totalPrice = goodsResponse.price.multiply(BigDecimal(request.quantity))
            status = OrderStatus.PENDING
        }
        orderMap[order.id!!] = order

        return toResponse(order)
    }

    fun getOrderById(id: Long): OrderResponse {
        val order = orderMap[id] ?: throw BusinessException(
            BusinessException.ORDER_NOT_FOUND,
            "订单不存在: $id"
        )
        return toResponse(order)
    }

    fun getOrderDetail(id: Long): OrderDetailResponse {
        val order = orderMap[id] ?: throw BusinessException(
            BusinessException.ORDER_NOT_FOUND,
            "订单不存在: $id"
        )
        return toDetailResponse(order)
    }

    fun listOrders(): List<OrderResponse> {
        return orderMap.values.map { toResponse(it) }
    }

    fun completeOrder(id: Long): OrderResponse {
        val order = orderMap[id] ?: throw BusinessException(
            BusinessException.ORDER_NOT_FOUND,
            "订单不存在: $id"
        )

        if (order.status != OrderStatus.PENDING) {
            throw BusinessException(
                BusinessException.INVALID_ORDER_STATUS,
                "订单状态异常，当前状态: ${order.status}"
            )
        }

        order.status = OrderStatus.COMPLETED
        return toResponse(order)
    }

    private fun getGoodsFromGoodsService(goodsId: Long): GoodsResponse {
        val restTemplate = RestTemplate()
        val url = "$goodsServiceUrl/api/goods/$goodsId"
        try {
            val response = restTemplate.getForObject(url, Map::class.java)
            val data = response?.get("data") as? Map<*, *>
            return GoodsResponse(
                id = (data?.get("id") as? Number)?.toLong() ?: 0,
                name = data?.get("name") as? String ?: "",
                price = BigDecimal(data?.get("price").toString())
            )
        } catch (e: Exception) {
            throw BusinessException(
                BusinessException.GOODS_NOT_FOUND,
                "调用 goods 服务失败: ${e.message}"
            )
        }
    }

    private fun reduceStock(goodsId: Long, quantity: Int) {
        val restTemplate = RestTemplate()
        val url = "$goodsServiceUrl/api/goods/reduce-stock"
        try {
            val request = mapOf("goodsId" to goodsId, "quantity" to quantity)
            restTemplate.postForObject(url, request, Map::class.java)
        } catch (e: Exception) {
            throw BusinessException(
                BusinessException.INSUFFICIENT_STOCK,
                "调用 goods 服务扣减库存失败: ${e.message}"
            )
        }
    }

    private data class GoodsResponse(
        val id: Long,
        val name: String,
        val price: BigDecimal
    )

    private fun toResponse(order: Order): OrderResponse {
        return OrderResponse(
            id = order.id!!,
            goodsId = order.goodsId,
            goodsName = order.goodsName,
            quantity = order.quantity,
            unitPrice = order.unitPrice,
            totalPrice = order.totalPrice,
            status = order.status,
            userId = order.userId
        )
    }

    private fun toDetailResponse(order: Order): OrderDetailResponse {
        return OrderDetailResponse(
            id = order.id!!,
            goodsId = order.goodsId,
            goodsName = order.goodsName,
            quantity = order.quantity,
            unitPrice = order.unitPrice,
            totalPrice = order.totalPrice,
            status = order.status,
            userId = order.userId,
            createdAt = order.createdAt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
            updatedAt = order.updatedAt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        )
    }
}
