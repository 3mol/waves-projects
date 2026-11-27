package cc.miaooo.waves.order.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.PackageStatus
import cc.miaooo.waves.order.dto.CreatePackageRequest
import cc.miaooo.waves.order.dto.HandoverRequest
import cc.miaooo.waves.order.dto.PackageResponse
import cc.miaooo.waves.order.dto.WeighRequest
import cc.miaooo.waves.order.security.OrderPermission
import cc.miaooo.waves.order.security.RequirePermission
import cc.miaooo.waves.order.service.PackageService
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
@RequestMapping("/api/package")
class PackageController(private val packageService: PackageService) {

    @RequirePermission(OrderPermission.PACKAGE_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreatePackageRequest): ResponseDto<PackageResponse> =
        ResponseDto.success(packageService.create(request))

    @RequirePermission(OrderPermission.PACKAGE_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<StatusStatsResponse> =
        ResponseDto.success(packageService.stats())

    @RequirePermission(OrderPermission.PACKAGE_READ)
    @GetMapping("/code/{packageCode}")
    fun getByCode(@PathVariable packageCode: String): ResponseDto<PackageResponse> =
        ResponseDto.success(packageService.getByCode(packageCode))

    @RequirePermission(OrderPermission.PACKAGE_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<PackageStatus>?,
    ): ResponseDto<PageResponse<PackageResponse>> =
        ResponseDto.success(packageService.list(PageRequest.of(page, size), statuses))

    @RequirePermission(OrderPermission.PACKAGE_READ)
    @GetMapping("/by-fulfillment/{fulfillmentOrderCode}")
    fun listByFulfillment(@PathVariable fulfillmentOrderCode: String): ResponseDto<List<PackageResponse>> =
        ResponseDto.success(packageService.findByFulfillmentCode(fulfillmentOrderCode).map { packageService.toResponse(it) })

    @RequirePermission(OrderPermission.PACKAGE_WRITE)
    @PutMapping("/code/{packageCode}/weigh")
    fun weigh(
        @PathVariable packageCode: String,
        @Valid @RequestBody request: WeighRequest
    ): ResponseDto<PackageResponse> =
        ResponseDto.success(packageService.weigh(packageCode, request.weight))

    @RequirePermission(OrderPermission.PACKAGE_WRITE)
    @PutMapping("/code/{packageCode}/pack")
    fun pack(@PathVariable packageCode: String): ResponseDto<PackageResponse> =
        ResponseDto.success(packageService.pack(packageCode))

    @RequirePermission(OrderPermission.PACKAGE_HANDOVER)
    @PutMapping("/code/{packageCode}/handover")
    fun handover(
        @PathVariable packageCode: String,
        @RequestBody request: HandoverRequest
    ): ResponseDto<PackageResponse> =
        ResponseDto.success(packageService.handover(packageCode, request))
}
