package cc.miaooo.waves.transfer.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.TransferPlanStatus
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.transfer.dto.CreateTransferPlanRequest
import cc.miaooo.waves.transfer.dto.ImportQuotaBatchItem
import cc.miaooo.waves.transfer.dto.ImportQuotaBatchRequest
import cc.miaooo.waves.transfer.dto.ImportQuotaBatchResult
import cc.miaooo.waves.transfer.dto.QuotaRemainingResponse
import cc.miaooo.waves.transfer.dto.TransferOrderStatsResponse
import cc.miaooo.waves.transfer.dto.TransferPlanResponse
import cc.miaooo.waves.transfer.security.RequirePermission
import cc.miaooo.waves.transfer.security.TransferPermission
import cc.miaooo.waves.transfer.service.TransferPlanService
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

/** 调拨计划 API（docs/transfer-ddd/01-plan-aggregate.md §11） */
@RestController
@RequestMapping("/api/transfer-plan")
class TransferPlanController(
    private val transferPlanService: TransferPlanService,
) {

    @RequirePermission(TransferPermission.PLAN_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateTransferPlanRequest): ResponseDto<TransferPlanResponse> =
        ResponseDto.success(transferPlanService.create(request))

    @RequirePermission(TransferPermission.PLAN_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<TransferPlanStatus>?,
    ): ResponseDto<PageResponse<TransferPlanResponse>> =
        ResponseDto.success(transferPlanService.list(PageRequest.of(page, size), statuses))

    /** 统计（页面契约四件套之二，KPI 卡数据源）。字面量路由，声明在 /code/{code} 之前。 */
    @RequirePermission(TransferPermission.PLAN_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<TransferOrderStatsResponse> =
        ResponseDto.success(transferPlanService.stats())

    @RequirePermission(TransferPermission.PLAN_READ)
    @GetMapping("/code/{code}")
    fun getByCode(@PathVariable code: String): ResponseDto<TransferPlanResponse> =
        ResponseDto.success(transferPlanService.getByCode(code))

    @RequirePermission(TransferPermission.PLAN_READ)
    @GetMapping("/code/{code}/remaining")
    fun remaining(@PathVariable code: String): ResponseDto<List<QuotaRemainingResponse>> =
        ResponseDto.success(transferPlanService.remaining(code))

    @RequirePermission(TransferPermission.PLAN_WRITE)
    @PutMapping("/code/{code}/submit")
    fun submit(@PathVariable code: String): ResponseDto<TransferPlanResponse> =
        ResponseDto.success(transferPlanService.submit(code))

    @RequirePermission(TransferPermission.PLAN_WRITE)
    @PutMapping("/code/{code}/finish")
    fun finish(@PathVariable code: String): ResponseDto<TransferPlanResponse> =
        ResponseDto.success(transferPlanService.finish(code))

    @RequirePermission(TransferPermission.PLAN_WRITE)
    @PutMapping("/code/{code}/cancel")
    fun cancel(@PathVariable code: String): ResponseDto<TransferPlanResponse> =
        ResponseDto.success(transferPlanService.cancel(code))

    @RequirePermission(TransferPermission.PLAN_WRITE)
    @PostMapping("/code/{code}/quota-batches")
    fun importBatch(
        @PathVariable code: String,
        @Valid @RequestBody request: ImportQuotaBatchRequest,
    ): ResponseDto<TransferPlanResponse> =
        ResponseDto.success(transferPlanService.importBatch(code, request))

    @RequirePermission(TransferPermission.PLAN_WRITE)
    @PostMapping("/import-batches")
    fun importBatches(
        @Valid @RequestBody items: List<ImportQuotaBatchItem>,
    ): ResponseDto<List<ImportQuotaBatchResult>> =
        ResponseDto.success(transferPlanService.importBatches(items))

    @RequirePermission(TransferPermission.PLAN_WRITE)
    @DeleteMapping("/code/{code}/quota-batches/{batchCode}")
    fun removeBatch(
        @PathVariable code: String,
        @PathVariable batchCode: String,
    ): ResponseDto<TransferPlanResponse> =
        ResponseDto.success(transferPlanService.removeBatch(code, batchCode))
}
