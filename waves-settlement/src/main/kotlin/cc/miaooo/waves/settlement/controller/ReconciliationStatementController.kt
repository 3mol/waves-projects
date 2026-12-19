package cc.miaooo.waves.settlement.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.ReconciliationStatus
import cc.miaooo.waves.settlement.dto.CounterpartyFeedbackRequest
import cc.miaooo.waves.settlement.dto.CreateReconciliationStatementRequest
import cc.miaooo.waves.settlement.dto.ReconciliationStatementResponse
import cc.miaooo.waves.settlement.dto.ResolveDiscrepancyRequest
import cc.miaooo.waves.settlement.security.RequirePermission
import cc.miaooo.waves.settlement.security.SettlementPermission
import cc.miaooo.waves.settlement.service.ReconciliationStatementService
import jakarta.validation.Valid
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/reconciliation-statement")
class ReconciliationStatementController(
    private val statementService: ReconciliationStatementService,
) {

    @RequirePermission(SettlementPermission.RECON_WRITE)
    @PostMapping
    fun create(
        @Valid @RequestBody request: CreateReconciliationStatementRequest,
    ): ResponseDto<ReconciliationStatementResponse> =
        ResponseDto.success(statementService.create(request))

    @RequirePermission(SettlementPermission.RECON_READ)
    @GetMapping
    fun list(
        @RequestParam(required = false) counterpartyCode: String?,
        @RequestParam(required = false) settlementOrderCode: String?,
        @RequestParam(required = false) status: ReconciliationStatus?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<ReconciliationStatementResponse>> =
        ResponseDto.success(statementService.list(counterpartyCode, settlementOrderCode, status, page, size))

    @RequirePermission(SettlementPermission.RECON_READ)
    @GetMapping("/code/{code}")
    fun getByCode(@PathVariable code: String): ResponseDto<ReconciliationStatementResponse> =
        ResponseDto.success(statementService.getByCode(code))

    @RequirePermission(SettlementPermission.RECON_WRITE)
    @PutMapping("/code/{code}/send")
    fun send(@PathVariable code: String): ResponseDto<ReconciliationStatementResponse> =
        ResponseDto.success(statementService.send(code))

    @RequirePermission(SettlementPermission.RECON_WRITE)
    @PutMapping("/code/{code}/feedback")
    fun feedback(
        @PathVariable code: String,
        @Valid @RequestBody request: CounterpartyFeedbackRequest,
    ): ResponseDto<ReconciliationStatementResponse> =
        ResponseDto.success(statementService.recordCounterpartyFeedback(code, request))

    @RequirePermission(SettlementPermission.RECON_WRITE)
    @PutMapping("/code/{code}/discrepancies/{discrepancyCode}/resolve")
    fun resolveDiscrepancy(
        @PathVariable code: String,
        @PathVariable discrepancyCode: String,
        @Valid @RequestBody request: ResolveDiscrepancyRequest,
    ): ResponseDto<ReconciliationStatementResponse> =
        ResponseDto.success(statementService.resolveDiscrepancy(code, discrepancyCode, request))

    @RequirePermission(SettlementPermission.RECON_CONFIRM)
    @PutMapping("/code/{code}/confirm")
    fun confirm(@PathVariable code: String): ResponseDto<ReconciliationStatementResponse> =
        ResponseDto.success(statementService.confirm(code))

    @RequirePermission(SettlementPermission.RECON_WRITE)
    @PutMapping("/code/{code}/cancel")
    fun cancel(@PathVariable code: String): ResponseDto<ReconciliationStatementResponse> =
        ResponseDto.success(statementService.cancel(code))

    @RequirePermission(SettlementPermission.RECON_READ, SettlementPermission.REPORT_EXPORT)
    @GetMapping("/code/{code}/export")
    fun export(
        @PathVariable code: String,
        @RequestParam(defaultValue = "xlsx") format: String,
    ): ResponseEntity<ByteArray> {
        val bytes = statementService.exportXlsx(code)
        val mediaType = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        )
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"reconciliation-$code.xlsx\"")
            .contentType(mediaType)
            .body(bytes)
    }
}
