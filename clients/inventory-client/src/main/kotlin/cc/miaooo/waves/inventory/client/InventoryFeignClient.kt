package cc.miaooo.waves.inventory.client

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.inventory.client.dto.ConfirmPartialRequest
import cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.InventoryClientResponse
import cc.miaooo.waves.inventory.client.dto.InboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam

@FeignClient(name = "waves-inventory", url = "\${inventory.service.url:http://waves-supply-chain:8080}")
interface InventoryFeignClient {

    @GetMapping("/api/warehouse")
    fun listWarehouses(
        @RequestParam("page") page: Int = 0,
        @RequestParam("size") size: Int = 200,
    ): ResponseDto<PageResponse<WarehouseClientResponse>>

    @GetMapping("/api/warehouse/code/{code}")
    fun getWarehouseByCode(@PathVariable("code") code: String): ResponseDto<WarehouseClientResponse>

    @GetMapping("/api/inventory/by-sku/{skuCode}")
    fun listBySku(@PathVariable("skuCode") skuCode: String): ResponseDto<List<InventoryClientResponse>>

    @GetMapping("/api/inventory/{warehouseCode}/{skuCode}")
    fun getInventory(
        @PathVariable("warehouseCode") warehouseCode: String,
        @PathVariable("skuCode") skuCode: String
    ): ResponseDto<InventoryClientResponse>

    @PostMapping("/api/inbound-order")
    fun createInboundOrder(@RequestBody request: CreateInboundOrderRequest): ResponseDto<InboundOrderClientResponse>

    @PutMapping("/api/inbound-order/code/{code}/confirm")
    fun confirmInboundOrder(@PathVariable("code") code: String): ResponseDto<InboundOrderClientResponse>

    @PostMapping("/api/outbound-order")
    fun createOutboundOrder(@RequestBody request: CreateOutboundOrderRequest): ResponseDto<OutboundOrderClientResponse>

    @GetMapping("/api/outbound-order/code/{code}")
    fun getOutboundOrderByCode(@PathVariable("code") code: String): ResponseDto<OutboundOrderClientResponse>

    @PutMapping("/api/outbound-order/code/{code}/confirm")
    fun confirmOutboundOrder(@PathVariable("code") code: String): ResponseDto<OutboundOrderClientResponse>

    @PutMapping("/api/outbound-order/code/{code}/confirm-partial")
    fun confirmPartialOutboundOrder(
        @PathVariable("code") code: String,
        @RequestBody request: ConfirmPartialRequest,
    ): ResponseDto<OutboundOrderClientResponse>

    @PutMapping("/api/outbound-order/code/{code}/cancel")
    fun cancelOutboundOrder(@PathVariable("code") code: String): ResponseDto<OutboundOrderClientResponse>
}

