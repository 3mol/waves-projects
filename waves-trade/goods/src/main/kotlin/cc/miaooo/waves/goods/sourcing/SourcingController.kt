package cc.miaooo.waves.goods.sourcing

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.goods.security.GoodsPermission
import cc.miaooo.waves.goods.security.RequirePermission
import cc.miaooo.waves.goods.sourcing.dto.CreateSourcingJobRequest
import cc.miaooo.waves.goods.sourcing.dto.SourcingDraftDetailResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingDraftSummaryResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingImportResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingJobResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingProvidersResponse
import cc.miaooo.waves.goods.sourcing.dto.UpdateSourcingDraftRequest
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraftStatus
import cc.miaooo.waves.goods.sourcing.entity.SourcingJobStatus
import cc.miaooo.waves.goods.sourcing.service.SourcingDraftService
import cc.miaooo.waves.goods.sourcing.service.SourcingImportService
import cc.miaooo.waves.goods.sourcing.service.SourcingJobService
import cc.miaooo.waves.goods.util.AssetUrlResolver
import jakarta.servlet.http.HttpServletRequest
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
@RequestMapping("/api/goods/sourcing")
class SourcingController(
    private val jobService: SourcingJobService,
    private val draftService: SourcingDraftService,
    private val importService: SourcingImportService,
) {

    @RequirePermission(GoodsPermission.SOURCING_READ)
    @GetMapping("/providers")
    fun listProviders(): ResponseDto<SourcingProvidersResponse> =
        ResponseDto.success(jobService.listProviders())

    @RequirePermission(GoodsPermission.SOURCING_WRITE)
    @PostMapping("/jobs")
    fun createJob(@Valid @RequestBody request: CreateSourcingJobRequest): ResponseDto<SourcingJobResponse> =
        ResponseDto.success(jobService.submitOfferUrlsJob(request))

    @RequirePermission(GoodsPermission.SOURCING_READ)
    @GetMapping("/jobs")
    fun listJobs(
        @RequestParam(required = false) status: SourcingJobStatus? = null,
        @RequestParam(required = false) provider: String? = null,
        @RequestParam(defaultValue = "0") page: Int = 0,
        @RequestParam(defaultValue = "20") size: Int = 20,
    ): ResponseDto<PageResponse<SourcingJobResponse>> = ResponseDto.success(
        jobService.listJobs(status, provider, PageRequest.of(page, size.coerceIn(1, 100))),
    )

    @RequirePermission(GoodsPermission.SOURCING_READ)
    @GetMapping("/jobs/{jobCode}")
    fun getJob(@PathVariable jobCode: String): ResponseDto<SourcingJobResponse> =
        ResponseDto.success(jobService.getJob(jobCode))

    @RequirePermission(GoodsPermission.SOURCING_WRITE)
    @PostMapping("/jobs/{jobCode}/sync")
    fun syncJob(@PathVariable jobCode: String): ResponseDto<SourcingJobResponse> =
        ResponseDto.success(jobService.syncJob(jobCode))

    @RequirePermission(GoodsPermission.SOURCING_READ)
    @GetMapping("/drafts")
    fun listDrafts(
        @RequestParam(required = false) draftStatus: SourcingDraftStatus? = null,
        @RequestParam(required = false) keyword: String? = null,
        @RequestParam(required = false) sourceOfferId: String? = null,
        @RequestParam(required = false) jobCode: String? = null,
        @RequestParam(defaultValue = "0") page: Int = 0,
        @RequestParam(defaultValue = "20") size: Int = 20,
    ): ResponseDto<PageResponse<SourcingDraftSummaryResponse>> = ResponseDto.success(
        draftService.listDrafts(draftStatus, keyword, sourceOfferId, jobCode, PageRequest.of(page, size.coerceIn(1, 100))),
    )

    @RequirePermission(GoodsPermission.SOURCING_READ)
    @GetMapping("/drafts/{draftCode}")
    fun getDraft(@PathVariable draftCode: String): ResponseDto<SourcingDraftDetailResponse> =
        ResponseDto.success(draftService.getDraftDetail(draftCode))

    @RequirePermission(GoodsPermission.SOURCING_WRITE)
    @PutMapping("/drafts/{draftCode}")
    fun updateDraft(
        @PathVariable draftCode: String,
        @RequestBody request: UpdateSourcingDraftRequest,
    ): ResponseDto<SourcingDraftDetailResponse> =
        ResponseDto.success(draftService.updateDraft(draftCode, request))

    @RequirePermission(GoodsPermission.SOURCING_WRITE)
    @PostMapping("/drafts/{draftCode}/retry-media")
    fun retryFailedMedia(
        @PathVariable draftCode: String,
        @RequestParam(required = false) mediaUploader: String? = null,
    ): ResponseDto<SourcingDraftDetailResponse> =
        ResponseDto.success(draftService.retryFailedMedia(draftCode, mediaUploader))

    @RequirePermission(
        GoodsPermission.SOURCING_WRITE,
        GoodsPermission.SPU_WRITE,
        GoodsPermission.SKU_WRITE,
        logical = LogicalMode.AND,
    )
    @PostMapping("/drafts/{draftCode}/import")
    fun importDraft(
        @PathVariable draftCode: String,
        httpRequest: HttpServletRequest? = null,
    ): ResponseDto<SourcingImportResponse> =
        ResponseDto.success(importService.importDraft(draftCode, AssetUrlResolver.extractRequestOrigin(httpRequest)))

    @RequirePermission(GoodsPermission.SOURCING_WRITE)
    @PostMapping("/drafts/{draftCode}/ignore")
    fun ignoreDraft(
        @PathVariable draftCode: String,
        @RequestParam(defaultValue = "false") restore: Boolean = false,
    ): ResponseDto<SourcingDraftDetailResponse> =
        ResponseDto.success(draftService.ignoreOrRestoreDraft(draftCode, restore))
}
