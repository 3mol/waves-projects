package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.inventory.dto.AuditChainVerificationResponse
import cc.miaooo.waves.inventory.dto.CostAccountingPeriodResponse
import cc.miaooo.waves.inventory.dto.InventoryCostAuditLogResponse
import cc.miaooo.waves.inventory.entity.InventoryCostAuditLog
import cc.miaooo.waves.inventory.repository.InventoryCostAuditLogRepository
import cc.miaooo.waves.inventory.security.InventoryPermission
import cc.miaooo.waves.inventory.security.RequirePermission
import cc.miaooo.waves.inventory.service.CostAccountingPeriodService
import cc.miaooo.waves.inventory.service.InventoryCostAuditService
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/inventory/cost")
class InventoryCostGovernanceController(
    private val periodService: CostAccountingPeriodService,
    private val auditLogRepository: InventoryCostAuditLogRepository,
    private val auditService: InventoryCostAuditService,
) {

    @RequirePermission(InventoryPermission.COST_READ)
    @GetMapping("/periods")
    fun listPeriods(): ResponseDto<List<CostAccountingPeriodResponse>> =
        ResponseDto.success(periodService.listPeriods())

    @RequirePermission(InventoryPermission.COST_RECALCULATE)
    @PostMapping("/periods/{periodKey}/close")
    fun closePeriod(@PathVariable periodKey: String): ResponseDto<CostAccountingPeriodResponse> =
        ResponseDto.success(periodService.closePeriod(periodKey))

    @RequirePermission(InventoryPermission.COST_AUDIT)
    @GetMapping("/audits")
    fun listAudits(
        @RequestParam(required = false) warehouseCode: String?,
        @RequestParam(required = false) skuCode: String?,
        @RequestParam(required = false) actionType: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<InventoryCostAuditLogResponse>> =
        ResponseDto.success(
            auditLogRepository.search(warehouseCode, skuCode, actionType, PageRequest.of(page, size))
                .toResponse { it.toResponse() },
        )

    @RequirePermission(InventoryPermission.COST_AUDIT)
    @GetMapping("/audits/verify-chain")
    fun verifyAuditChain(
        @RequestParam warehouseCode: String,
        @RequestParam skuCode: String,
    ): ResponseDto<AuditChainVerificationResponse> {
        val result = auditService.verifyChain(warehouseCode, skuCode)
        return ResponseDto.success(
            AuditChainVerificationResponse(
                warehouseCode = result.warehouseCode,
                skuCode = result.skuCode,
                valid = result.valid,
                recordCount = result.recordCount,
                brokenAtAuditCode = result.brokenAtAuditCode,
                expectedPrevHash = result.expectedPrevHash,
                actualPrevHash = result.actualPrevHash,
                expectedRecordHash = result.expectedRecordHash,
                actualRecordHash = result.actualRecordHash,
            ),
        )
    }

    private fun InventoryCostAuditLog.toResponse() = InventoryCostAuditLogResponse(
        id = id,
        auditCode = auditCode,
        warehouseCode = warehouseCode,
        skuCode = skuCode,
        actionType = actionType,
        adjustmentCode = adjustmentCode,
        ledgerId = ledgerId,
        sourceDocType = sourceDocType,
        sourceDocCode = sourceDocCode,
        beforeSnapshotJson = beforeSnapshotJson,
        afterSnapshotJson = afterSnapshotJson,
        deltaQty = deltaQty,
        deltaCostBase = deltaCostBase,
        varianceAmountBase = varianceAmountBase,
        reasonCode = reasonCode,
        reasonDetail = reasonDetail,
        operatorId = operatorId,
        operatorName = operatorName,
        traceId = traceId,
        prevHash = prevHash,
        recordHash = recordHash,
        createdAt = createdAt,
    )
}
