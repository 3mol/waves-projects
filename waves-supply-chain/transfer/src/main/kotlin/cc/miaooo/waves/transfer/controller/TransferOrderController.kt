package cc.miaooo.waves.transfer.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.TransferStatus
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.transfer.dto.CancelItemsRequest
import cc.miaooo.waves.transfer.dto.CancelTransferRequest
import cc.miaooo.waves.transfer.dto.CreateTransferOrderRequest
import cc.miaooo.waves.transfer.dto.ReplaceItemsRequest
import cc.miaooo.waves.transfer.dto.TransferFlowResponse
import cc.miaooo.waves.transfer.dto.TransferOrderResponse
import cc.miaooo.waves.transfer.dto.TransferOrderStatsResponse
import cc.miaooo.waves.transfer.security.RequirePermission
import cc.miaooo.waves.transfer.security.TransferPermission
import cc.miaooo.waves.transfer.service.TransferFulfillmentService
import cc.miaooo.waves.transfer.service.TransferOrderService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** 调拨单 API（#44：装箱/交运迁履约聚合 /api/transfer-fulfillment） */
@RestController
@RequestMapping("/api/transfer-order")
class TransferOrderController(
    private val transferOrderService: TransferOrderService,
    private val transferFulfillmentService: TransferFulfillmentService,
) {

    @RequirePermission(TransferPermission.ORDER_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateTransferOrderRequest): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.create(request))

    @RequirePermission(TransferPermission.ORDER_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<TransferStatus>?,
    ): ResponseDto<PageResponse<TransferOrderResponse>> =
        ResponseDto.success(transferOrderService.list(PageRequest.of(page, size), statuses))

    /** 统计（页面契约四件套之二，KPI 卡数据源）。字面量路由，声明在 /code/{code} 之前。 */
    @RequirePermission(TransferPermission.ORDER_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<TransferOrderStatsResponse> =
        ResponseDto.success(transferOrderService.stats())

    @RequirePermission(TransferPermission.ORDER_READ)
    @GetMapping("/code/{code}")
    fun getByCode(@PathVariable code: String): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.getByCode(code))

    @RequirePermission(TransferPermission.ORDER_CONFIRM)
    @PutMapping("/code/{code}/confirm")
    fun confirm(@PathVariable code: String): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.confirm(code))

    @RequirePermission(TransferPermission.ORDER_WRITE)
    @PutMapping("/code/{code}/cancel")
    fun cancel(
        @PathVariable code: String,
        @RequestBody(required = false) request: CancelTransferRequest?,
    ): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.cancel(code, request))

    @RequirePermission(TransferPermission.ORDER_WRITE)
    @PutMapping("/code/{code}/items")
    fun replaceItems(
        @PathVariable code: String,
        @Valid @RequestBody request: ReplaceItemsRequest,
    ): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.replaceItems(code, request))

    @RequirePermission(TransferPermission.ORDER_WRITE)
    @PutMapping("/code/{code}/cancel-items")
    fun cancelItems(
        @PathVariable code: String,
        @Valid @RequestBody request: CancelItemsRequest,
    ): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.cancelItems(code, request))

    @RequirePermission(TransferPermission.ORDER_READ)
    @GetMapping("/code/{code}/flows")
    fun getFlows(@PathVariable code: String): ResponseDto<List<TransferFlowResponse>> =
        ResponseDto.success(transferOrderService.getFlows(code))

    @RequirePermission(TransferPermission.ORDER_READ)
    @GetMapping("/code/{code}/boxes")
    fun listBoxes(@PathVariable code: String): ResponseDto<List<cc.miaooo.waves.transfer.dto.BoxResponse>> {
        // 箱已迁履约聚合：经调拨单 fulfillmentCode 反查（挂接对账视图）
        val order = transferOrderService.getByCode(code)
        val boxes = order.fulfillmentCode
            ?.let { transferFulfillmentService.getByCode(it).boxes }
            ?: emptyList()
        return ResponseDto.success(boxes)
    }
}

/** 箱查询（既有路由保留，改经履约仓储） */
@RestController
@RequestMapping("/api/box")
class BoxController(
    private val transferFulfillmentService: TransferFulfillmentService,
) {

    @RequirePermission(TransferPermission.ORDER_READ)
    @GetMapping("/code/{boxCode}")
    fun getByCode(@PathVariable boxCode: String): ResponseDto<cc.miaooo.waves.transfer.dto.BoxResponse> =
        ResponseDto.success(transferFulfillmentService.getBox(boxCode))
}
