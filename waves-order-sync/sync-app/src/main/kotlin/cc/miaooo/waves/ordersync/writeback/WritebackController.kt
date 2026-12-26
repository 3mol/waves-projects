package cc.miaooo.waves.ordersync.writeback

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.ordersync.security.OrderSyncPermission
import cc.miaooo.waves.ordersync.security.RequirePermission
import cc.miaooo.waves.ordersync.writeback.dto.FulfillmentWritebackResponse
import cc.miaooo.waves.ordersync.writeback.dto.OrderCancelWritebackResponse
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/sync")
class WritebackController(
    private val trackingWritebackService: TrackingWritebackService,
    private val orderCancelWritebackService: OrderCancelWritebackService,
) {

    @RequirePermission(OrderSyncPermission.SYNC_WRITEBACK_READ)
    @GetMapping("/fulfillment-writebacks")
    fun listFulfillmentWritebacks(
        @RequestParam(required = false) shopCode: String? = null,
        @RequestParam(required = false) status: WritebackStatus? = null,
        @RequestParam(required = false) packageCode: String? = null,
        @RequestParam(required = false) salesOrderCode: String? = null,
        @RequestParam(defaultValue = "0") page: Int = 0,
        @RequestParam(defaultValue = "20") size: Int = 20,
    ): ResponseDto<PageResponse<FulfillmentWritebackResponse>> =
        ResponseDto.success(
            trackingWritebackService.list(
                shopCode,
                status,
                packageCode,
                salesOrderCode,
                PageRequest.of(page, size.coerceIn(1, 100)),
            ),
        )

    @RequirePermission(OrderSyncPermission.SYNC_WRITEBACK_WRITE)
    @PostMapping("/fulfillment-writebacks/{packageCode}/retry")
    fun retryFulfillmentWriteback(
        @PathVariable packageCode: String,
    ): ResponseDto<FulfillmentWritebackResponse> =
        ResponseDto.success(trackingWritebackService.retryByPackageCode(packageCode))

    @RequirePermission(OrderSyncPermission.SYNC_WRITEBACK_READ)
    @GetMapping("/order-cancels")
    fun listOrderCancels(
        @RequestParam(required = false) shopCode: String? = null,
        @RequestParam(required = false) status: WritebackStatus? = null,
        @RequestParam(required = false) salesOrderCode: String? = null,
        @RequestParam(defaultValue = "0") page: Int = 0,
        @RequestParam(defaultValue = "20") size: Int = 20,
    ): ResponseDto<PageResponse<OrderCancelWritebackResponse>> =
        ResponseDto.success(
            orderCancelWritebackService.list(
                shopCode,
                status,
                salesOrderCode,
                PageRequest.of(page, size.coerceIn(1, 100)),
            ),
        )

    @RequirePermission(OrderSyncPermission.SYNC_WRITEBACK_WRITE)
    @PostMapping("/order-cancels/{salesOrderCode}/retry")
    fun retryOrderCancel(
        @PathVariable salesOrderCode: String,
    ): ResponseDto<OrderCancelWritebackResponse> =
        ResponseDto.success(orderCancelWritebackService.retryBySalesOrderCode(salesOrderCode))
}
