package cc.miaooo.waves.logistics.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.logistics.dto.CreateMultiPackageShipmentRequest
import cc.miaooo.waves.logistics.dto.DeliverBoxRequest
import cc.miaooo.waves.logistics.dto.MultiPackageShipmentResponse
import cc.miaooo.waves.logistics.security.LogisticsPermission
import cc.miaooo.waves.logistics.security.RequirePermission
import cc.miaooo.waves.logistics.service.MultiPackageShipmentService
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
@RequestMapping("/api/multi-package-shipment")
class MultiPackageShipmentController(
    private val multiPackageShipmentService: MultiPackageShipmentService
) {

    @RequirePermission(LogisticsPermission.SHIPMENT_WRITE)
    @PostMapping
    fun create(
        @Valid @RequestBody request: CreateMultiPackageShipmentRequest
    ): ResponseDto<MultiPackageShipmentResponse> =
        ResponseDto.success(multiPackageShipmentService.create(request))

    @RequirePermission(LogisticsPermission.SHIPMENT_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<StatusStatsResponse> =
        ResponseDto.success(multiPackageShipmentService.stats())

    @RequirePermission(LogisticsPermission.SHIPMENT_READ)
    @GetMapping("/code/{shipmentCode}")
    fun getByCode(@PathVariable shipmentCode: String): ResponseDto<MultiPackageShipmentResponse> =
        ResponseDto.success(multiPackageShipmentService.getByCode(shipmentCode))

    @RequirePermission(LogisticsPermission.SHIPMENT_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<ShipmentStatus>?,
    ): ResponseDto<PageResponse<MultiPackageShipmentResponse>> =
        ResponseDto.success(multiPackageShipmentService.list(PageRequest.of(page, size), statuses))

    @RequirePermission(LogisticsPermission.SHIPMENT_WRITE)
    @PutMapping("/code/{shipmentCode}/dispatch")
    fun dispatch(@PathVariable shipmentCode: String): ResponseDto<MultiPackageShipmentResponse> =
        ResponseDto.success(multiPackageShipmentService.dispatch(shipmentCode))

    @RequirePermission(LogisticsPermission.SHIPMENT_WRITE)
    @PutMapping("/code/{shipmentCode}/deliver-box")
    fun deliverBox(
        @PathVariable shipmentCode: String,
        @Valid @RequestBody request: DeliverBoxRequest
    ): ResponseDto<MultiPackageShipmentResponse> =
        ResponseDto.success(multiPackageShipmentService.deliverBox(shipmentCode, request))
}
