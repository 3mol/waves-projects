package cc.miaooo.waves.order.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.order.dto.CreateOrderRequest
import cc.miaooo.waves.order.dto.OrderDetailResponse
import cc.miaooo.waves.order.dto.OrderResponse
import cc.miaooo.waves.order.service.OrderService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/orders")
class OrderController(private val orderService: OrderService) {

    @PostMapping
    fun createOrder(@Valid @RequestBody request: CreateOrderRequest): ResponseDto<OrderResponse> {
        return ResponseDto.success(orderService.createOrder(request))
    }

    @GetMapping("/{id}")
    fun getOrderById(@PathVariable id: Long): ResponseDto<OrderResponse> {
        return ResponseDto.success(orderService.getOrderById(id))
    }

    @GetMapping("/{id}/detail")
    fun getOrderDetail(@PathVariable id: Long): ResponseDto<OrderDetailResponse> {
        return ResponseDto.success(orderService.getOrderDetail(id))
    }

    @GetMapping
    fun listOrders(): ResponseDto<List<OrderResponse>> {
        return ResponseDto.success(orderService.listOrders())
    }

    @PostMapping("/{id}/complete")
    fun completeOrder(@PathVariable id: Long): ResponseDto<OrderResponse> {
        return ResponseDto.success(orderService.completeOrder(id))
    }
}
