package cc.miaooo.waves.settlement.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementOrderStatus
import cc.miaooo.waves.settlement.dto.CreateSettlementOrderRequest
import cc.miaooo.waves.settlement.dto.SettlementOrderResponse
import cc.miaooo.waves.settlement.security.RequirePermission
import cc.miaooo.waves.settlement.security.SettlementPermission
import cc.miaooo.waves.settlement.service.SettlementOrderService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/settlement-order")
class SettlementOrderController(
    private val settlementOrderService: SettlementOrderService
) {

    @RequirePermission(SettlementPermission.ORDER_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateSettlementOrderRequest): ResponseDto<SettlementOrderResponse> =
        ResponseDto.success(settlementOrderService.create(request))

    @RequirePermission(SettlementPermission.ORDER_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<StatusStatsResponse> =
        ResponseDto.success(settlementOrderService.stats())

    @RequirePermission(SettlementPermission.ORDER_READ)
    @GetMapping("/code/{code}")
    fun getByCode(@PathVariable code: String): ResponseDto<SettlementOrderResponse> =
        ResponseDto.success(settlementOrderService.getByCode(code))

    @RequirePermission(SettlementPermission.ORDER_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "counterpartyCode", required = false) counterpartyCode: String?,
        @RequestParam(name = "status", required = false) statuses: List<SettlementOrderStatus>?,
        @RequestParam(name = "direction", required = false) direction: SettlementDirection?
    ): ResponseDto<PageResponse<SettlementOrderResponse>> =
        ResponseDto.success(settlementOrderService.list(page, size, counterpartyCode, statuses, direction))

    @RequirePermission(SettlementPermission.ORDER_READ)
    @GetMapping("/by-counterparty/{type}/{code}")
    fun byCounterparty(
        @PathVariable type: CounterpartyType,
        @PathVariable code: String
    ): ResponseDto<List<SettlementOrderResponse>> =
        ResponseDto.success(settlementOrderService.listByCounterparty(type, code))

    @RequirePermission(SettlementPermission.ORDER_CONFIRM)
    @PutMapping("/code/{code}/confirm")
    fun confirm(@PathVariable code: String): ResponseDto<SettlementOrderResponse> =
        ResponseDto.success(settlementOrderService.confirm(code))

    @RequirePermission(SettlementPermission.ORDER_WRITE)
    @PutMapping("/code/{code}/reconcile")
    fun reconcile(@PathVariable code: String): ResponseDto<SettlementOrderResponse> =
        ResponseDto.success(settlementOrderService.reconcile(code))

    @RequirePermission(SettlementPermission.ORDER_WRITE)
    @PutMapping("/code/{code}/cancel")
    fun cancel(@PathVariable code: String): ResponseDto<SettlementOrderResponse> =
        ResponseDto.success(settlementOrderService.cancel(code))

    @RequirePermission(SettlementPermission.ORDER_CONFIRM)
    @PutMapping("/code/{code}/close")
    fun close(@PathVariable code: String): ResponseDto<SettlementOrderResponse> =
        ResponseDto.success(settlementOrderService.close(code))
}
