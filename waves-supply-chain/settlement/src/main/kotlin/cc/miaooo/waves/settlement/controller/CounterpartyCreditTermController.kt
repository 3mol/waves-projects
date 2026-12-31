package cc.miaooo.waves.settlement.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.settlement.dto.CounterpartyCreditTermResponse
import cc.miaooo.waves.settlement.dto.UpdateCreditTermRequest
import cc.miaooo.waves.settlement.dto.UpsertCreditTermRequest
import cc.miaooo.waves.settlement.security.RequirePermission
import cc.miaooo.waves.settlement.security.SettlementPermission
import cc.miaooo.waves.settlement.service.CounterpartyCreditTermService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/credit-term")
class CounterpartyCreditTermController(
    private val creditTermService: CounterpartyCreditTermService,
) {

    @RequirePermission(SettlementPermission.CREDIT_TERM_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: UpsertCreditTermRequest): ResponseDto<CounterpartyCreditTermResponse> =
        ResponseDto.success(creditTermService.create(request))

    @RequirePermission(SettlementPermission.CREDIT_TERM_WRITE)
    @PutMapping("/{termCode}")
    fun update(
        @PathVariable termCode: String,
        @Valid @RequestBody request: UpdateCreditTermRequest,
    ): ResponseDto<CounterpartyCreditTermResponse> =
        ResponseDto.success(creditTermService.update(termCode, request))

    @RequirePermission(SettlementPermission.CREDIT_TERM_READ)
    @GetMapping("/code/{termCode}")
    fun getByCode(@PathVariable termCode: String): ResponseDto<CounterpartyCreditTermResponse> =
        ResponseDto.success(creditTermService.getByCode(termCode))

    @RequirePermission(SettlementPermission.CREDIT_TERM_READ)
    @GetMapping
    fun list(
        @RequestParam(required = false) counterpartyType: CounterpartyType?,
        @RequestParam(required = false) counterpartyCode: String?,
        @RequestParam(required = false) status: Int?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<CounterpartyCreditTermResponse>> =
        ResponseDto.success(creditTermService.list(counterpartyType, counterpartyCode, status, page, size))
}
