package cc.miaooo.waves.settlement.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.settlement.dto.CreateSettlementItemRequest
import cc.miaooo.waves.settlement.dto.SettlementItemResponse
import cc.miaooo.waves.settlement.security.RequirePermission
import cc.miaooo.waves.settlement.security.SettlementPermission
import cc.miaooo.waves.settlement.service.SettlementItemService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/settlement-item")
class SettlementItemController(
    private val settlementItemService: SettlementItemService
) {

    @RequirePermission(SettlementPermission.ITEM_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateSettlementItemRequest): ResponseDto<SettlementItemResponse> =
        ResponseDto.success(settlementItemService.create(request))

    @RequirePermission(SettlementPermission.ITEM_READ)
    @GetMapping("/code/{itemCode}")
    fun getByCode(@PathVariable itemCode: String): ResponseDto<SettlementItemResponse> =
        ResponseDto.success(settlementItemService.getByCode(itemCode))

    @RequirePermission(SettlementPermission.ITEM_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "unbilled", required = false) unbilled: Boolean?,
        @RequestParam(name = "direction", required = false) direction: SettlementDirection?
    ): ResponseDto<PageResponse<SettlementItemResponse>> =
        ResponseDto.success(settlementItemService.list(page, size, unbilled, direction))

    @RequirePermission(SettlementPermission.ITEM_READ)
    @GetMapping("/by-source/{sourceType}/{sourceCode}")
    fun bySource(
        @PathVariable sourceType: SettlementSourceType,
        @PathVariable sourceCode: String
    ): ResponseDto<SettlementItemResponse> {
        // 全系统约定：查不到即抛 *_NOT_FOUND，不再返回 success(null) 产生「code=200 但 data=null」的双形态
        val item = settlementItemService.findBySource(sourceType, sourceCode)
            ?: throw BusinessException(
                BusinessException.SETTLEMENT_ITEM_NOT_FOUND,
                "结算明细不存在: sourceType=$sourceType, sourceCode=$sourceCode"
            )
        return ResponseDto.success(settlementItemService.toResponse(item))
    }
}
