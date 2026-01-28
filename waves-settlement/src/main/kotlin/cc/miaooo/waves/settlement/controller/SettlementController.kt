package cc.miaooo.waves.settlement.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.settlement.dto.CreateSettlementRequest
import cc.miaooo.waves.settlement.dto.SettlementDetailResponse
import cc.miaooo.waves.settlement.dto.SettlementResponse
import cc.miaooo.waves.settlement.service.SettlementService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/settlements")
class SettlementController(private val settlementService: SettlementService) {

    @PostMapping
    fun createSettlement(@Valid @RequestBody request: CreateSettlementRequest): ResponseDto<SettlementResponse> {
        return ResponseDto.success(settlementService.createSettlement(request))
    }

    @GetMapping("/{id}")
    fun getSettlementById(@PathVariable id: Long): ResponseDto<SettlementResponse> {
        return ResponseDto.success(settlementService.getSettlementById(id))
    }

    @GetMapping("/{id}/detail")
    fun getSettlementDetail(@PathVariable id: Long): ResponseDto<SettlementDetailResponse> {
        return ResponseDto.success(settlementService.getSettlementDetail(id))
    }

    @GetMapping
    fun listSettlements(): ResponseDto<List<SettlementResponse>> {
        return ResponseDto.success(settlementService.listSettlements())
    }

    @PostMapping("/{id}/settle")
    fun settleSettlement(@PathVariable id: Long): ResponseDto<SettlementResponse> {
        return ResponseDto.success(settlementService.settleSettlement(id))
    }
}
