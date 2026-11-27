package cc.miaooo.waves.transfer.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.TransferFulfillmentStatus
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.transfer.dto.AddFulfillmentBoxRequest
import cc.miaooo.waves.transfer.dto.AddMemberRequest
import cc.miaooo.waves.transfer.dto.CreateFulfillmentRequest
import cc.miaooo.waves.transfer.dto.DispatchFulfillmentRequest
import cc.miaooo.waves.transfer.dto.DispatchResponse
import cc.miaooo.waves.transfer.dto.FulfillmentMemberResponse
import cc.miaooo.waves.transfer.dto.FulfillmentResponse
import cc.miaooo.waves.transfer.dto.TransferOrderStatsResponse
import cc.miaooo.waves.transfer.dto.MeasureBoxRequest
import cc.miaooo.waves.transfer.security.RequirePermission
import cc.miaooo.waves.transfer.security.TransferPermission
import cc.miaooo.waves.transfer.service.TransferFulfillmentService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** 调拨履约 API（docs/transfer-ddd/03-fulfillment-aggregate.md §11） */
@RestController
@RequestMapping("/api/transfer-fulfillment")
class TransferFulfillmentController(
    private val transferFulfillmentService: TransferFulfillmentService,
) {

    @RequirePermission(TransferPermission.FULFILLMENT_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateFulfillmentRequest): ResponseDto<FulfillmentResponse> =
        ResponseDto.success(transferFulfillmentService.create(request))

    @RequirePermission(TransferPermission.FULFILLMENT_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<TransferFulfillmentStatus>?,
    ): ResponseDto<PageResponse<FulfillmentResponse>> =
        ResponseDto.success(transferFulfillmentService.list(PageRequest.of(page, size), statuses))

    /** 统计（页面契约四件套之二，KPI 卡数据源）。字面量路由，声明在 /code/{code} 之前。 */
    @RequirePermission(TransferPermission.FULFILLMENT_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<TransferOrderStatsResponse> =
        ResponseDto.success(transferFulfillmentService.stats())

    @RequirePermission(TransferPermission.FULFILLMENT_READ)
    @GetMapping("/code/{code}")
    fun getByCode(@PathVariable code: String): ResponseDto<FulfillmentResponse> =
        ResponseDto.success(transferFulfillmentService.getByCode(code))

    @RequirePermission(TransferPermission.FULFILLMENT_READ)
    @GetMapping("/code/{code}/orders")
    fun memberOrders(@PathVariable code: String): ResponseDto<List<FulfillmentMemberResponse>> =
        ResponseDto.success(transferFulfillmentService.memberOrders(code))

    @RequirePermission(TransferPermission.FULFILLMENT_WRITE)
    @PostMapping("/code/{code}/members")
    fun addMember(
        @PathVariable code: String,
        @Valid @RequestBody request: AddMemberRequest,
    ): ResponseDto<FulfillmentResponse> =
        ResponseDto.success(transferFulfillmentService.addMember(code, request.transferOrderCode))

    @RequirePermission(TransferPermission.FULFILLMENT_WRITE)
    @PutMapping("/code/{code}/dispatch-to-warehouse")
    fun dispatchToWarehouse(@PathVariable code: String): ResponseDto<FulfillmentResponse> =
        ResponseDto.success(transferFulfillmentService.dispatchToWarehouse(code))

    @RequirePermission(TransferPermission.FULFILLMENT_WRITE)
    @PostMapping("/code/{code}/boxes")
    fun addBox(
        @PathVariable code: String,
        @Valid @RequestBody request: AddFulfillmentBoxRequest,
    ): ResponseDto<FulfillmentResponse> =
        ResponseDto.success(transferFulfillmentService.addBox(code, request))

    @RequirePermission(TransferPermission.FULFILLMENT_WRITE)
    @DeleteMapping("/code/{code}/boxes/{boxCode}")
    fun removeBox(
        @PathVariable code: String,
        @PathVariable boxCode: String,
    ): ResponseDto<FulfillmentResponse> =
        ResponseDto.success(transferFulfillmentService.removeBox(code, boxCode))

    @RequirePermission(TransferPermission.FULFILLMENT_WRITE)
    @PutMapping("/code/{code}/boxes/{boxCode}/measurements")
    fun measureBox(
        @PathVariable code: String,
        @PathVariable boxCode: String,
        @Valid @RequestBody request: MeasureBoxRequest,
    ): ResponseDto<FulfillmentResponse> =
        ResponseDto.success(transferFulfillmentService.measureBox(code, boxCode, request))

    @RequirePermission(TransferPermission.FULFILLMENT_WRITE)
    @PutMapping("/code/{code}/complete-packing")
    fun completePacking(@PathVariable code: String): ResponseDto<FulfillmentResponse> =
        ResponseDto.success(transferFulfillmentService.completePacking(code))

    @RequirePermission(TransferPermission.FULFILLMENT_WRITE)
    @PutMapping("/code/{code}/repack")
    fun repack(@PathVariable code: String): ResponseDto<FulfillmentResponse> =
        ResponseDto.success(transferFulfillmentService.repack(code))

    @RequirePermission(TransferPermission.FULFILLMENT_DISPATCH)
    @PostMapping("/code/{code}/dispatch")
    fun dispatch(
        @PathVariable code: String,
        @Valid @RequestBody request: DispatchFulfillmentRequest,
    ): ResponseDto<DispatchResponse> =
        ResponseDto.success(transferFulfillmentService.dispatch(code, request))

    @RequirePermission(TransferPermission.FULFILLMENT_WRITE)
    @PutMapping("/code/{code}/cancel")
    fun cancel(@PathVariable code: String): ResponseDto<FulfillmentResponse> =
        ResponseDto.success(transferFulfillmentService.cancel(code))
}
