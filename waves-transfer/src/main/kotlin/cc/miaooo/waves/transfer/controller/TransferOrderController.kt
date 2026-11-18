package cc.miaooo.waves.transfer.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.transfer.dto.AddBoxRequest
import cc.miaooo.waves.transfer.dto.CreateTransferOrderRequest
import cc.miaooo.waves.transfer.dto.DispatchRequest
import cc.miaooo.waves.transfer.dto.DispatchResponse
import cc.miaooo.waves.transfer.dto.TransferOrderResponse
import cc.miaooo.waves.transfer.service.BoxService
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

@RestController
@RequestMapping("/api/transfer-order")
class TransferOrderController(
    private val transferOrderService: TransferOrderService,
    private val boxService: BoxService
) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreateTransferOrderRequest): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.create(request))

    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<TransferOrderResponse>> =
        ResponseDto.success(transferOrderService.list(PageRequest.of(page, size)))

    @GetMapping("/code/{code}")
    fun getByCode(@PathVariable code: String): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.getByCode(code))

    @PutMapping("/code/{code}/confirm")
    fun confirm(@PathVariable code: String): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.confirm(code))

    @PutMapping("/code/{code}/cancel")
    fun cancel(
        @PathVariable code: String,
        @org.springframework.web.bind.annotation.RequestBody(required = false) request: cc.miaooo.waves.transfer.dto.CancelTransferRequest?,
    ): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.cancel(code, request))

    @PutMapping("/code/{code}/items")
    fun replaceItems(
        @PathVariable code: String,
        @Valid @RequestBody request: cc.miaooo.waves.transfer.dto.ReplaceItemsRequest,
    ): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.replaceItems(code, request))

    @PutMapping("/code/{code}/cancel-items")
    fun cancelItems(
        @PathVariable code: String,
        @Valid @RequestBody request: cc.miaooo.waves.transfer.dto.CancelItemsRequest,
    ): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.cancelItems(code, request))

    @GetMapping("/code/{code}/flows")
    fun getFlows(@PathVariable code: String): ResponseDto<List<cc.miaooo.waves.transfer.dto.TransferFlowResponse>> =
        ResponseDto.success(transferOrderService.getFlows(code))

    @PostMapping("/code/{code}/boxes")
    fun addBox(
        @PathVariable code: String,
        @Valid @RequestBody request: AddBoxRequest
    ): ResponseDto<TransferOrderResponse> =
        ResponseDto.success(transferOrderService.addBox(code, request))

    @GetMapping("/code/{code}/boxes")
    fun listBoxes(@PathVariable code: String): ResponseDto<List<cc.miaooo.waves.transfer.dto.BoxResponse>> {
        val order = transferOrderService.getByCode(code)
        return ResponseDto.success(order.boxes)
    }

    @PostMapping("/dispatch")
    fun dispatch(@Valid @RequestBody request: DispatchRequest): ResponseDto<DispatchResponse> =
        ResponseDto.success(transferOrderService.dispatch(request))
}

@RestController
@RequestMapping("/api/box")
class BoxController(
    private val boxService: BoxService,
    private val transferOrderService: TransferOrderService
) {

    @GetMapping("/code/{boxCode}")
    fun getByCode(@PathVariable boxCode: String): ResponseDto<cc.miaooo.waves.transfer.dto.BoxResponse> =
        ResponseDto.success(transferOrderService.toBoxResponse(boxService.getByCode(boxCode)))
}
