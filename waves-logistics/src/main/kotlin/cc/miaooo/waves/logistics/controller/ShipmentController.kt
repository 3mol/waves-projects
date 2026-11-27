package cc.miaooo.waves.logistics.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.logistics.dto.CreateShipmentEventRequest
import cc.miaooo.waves.logistics.dto.CreateShipmentRequest
import cc.miaooo.waves.logistics.dto.ExceptionRequest
import cc.miaooo.waves.logistics.dto.ShipmentEventResponse
import cc.miaooo.waves.logistics.dto.ShipmentResponse
import cc.miaooo.waves.logistics.security.LogisticsPermission
import cc.miaooo.waves.logistics.security.RequirePermission
import cc.miaooo.waves.logistics.service.ShipmentService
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
@RequestMapping("/api/shipment")
class ShipmentController(private val shipmentService: ShipmentService) {

    @RequirePermission(LogisticsPermission.SHIPMENT_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateShipmentRequest): ResponseDto<ShipmentResponse> =
        ResponseDto.success(shipmentService.create(request))

    @RequirePermission(LogisticsPermission.SHIPMENT_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<StatusStatsResponse> =
        ResponseDto.success(shipmentService.stats())

    @RequirePermission(LogisticsPermission.SHIPMENT_READ)
    @GetMapping("/code/{shipmentCode}")
    fun getByCode(@PathVariable shipmentCode: String): ResponseDto<ShipmentResponse> =
        ResponseDto.success(shipmentService.getByCode(shipmentCode))

    @RequirePermission(LogisticsPermission.SHIPMENT_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<ShipmentStatus>?,
    ): ResponseDto<PageResponse<ShipmentResponse>> =
        ResponseDto.success(shipmentService.list(PageRequest.of(page, size), statuses))

    @RequirePermission(LogisticsPermission.SHIPMENT_READ)
    @GetMapping("/by-package/{packageCode}")
    fun listByPackage(@PathVariable packageCode: String): ResponseDto<List<ShipmentResponse>> =
        ResponseDto.success(shipmentService.listByPackage(packageCode))

    @RequirePermission(LogisticsPermission.SHIPMENT_WRITE)
    @PutMapping("/code/{shipmentCode}/print-label")
    fun printLabel(@PathVariable shipmentCode: String): ResponseDto<ShipmentResponse> =
        ResponseDto.success(shipmentService.printLabel(shipmentCode))

    @RequirePermission(LogisticsPermission.SHIPMENT_WRITE)
    @PutMapping("/code/{shipmentCode}/pick-up")
    fun pickUp(@PathVariable shipmentCode: String): ResponseDto<ShipmentResponse> =
        ResponseDto.success(shipmentService.pickUp(shipmentCode))

    @RequirePermission(LogisticsPermission.SHIPMENT_WRITE)
    @PutMapping("/code/{shipmentCode}/complete")
    fun complete(@PathVariable shipmentCode: String): ResponseDto<ShipmentResponse> =
        ResponseDto.success(shipmentService.complete(shipmentCode))

    @RequirePermission(LogisticsPermission.SHIPMENT_WRITE)
    @PutMapping("/code/{shipmentCode}/exception")
    fun markException(
        @PathVariable shipmentCode: String,
        @Valid @RequestBody request: ExceptionRequest
    ): ResponseDto<ShipmentResponse> =
        ResponseDto.success(shipmentService.markException(shipmentCode, request.description))

    @RequirePermission(LogisticsPermission.SHIPMENT_WRITE)
    @PostMapping("/code/{shipmentCode}/event")
    fun addEvent(
        @PathVariable shipmentCode: String,
        @Valid @RequestBody request: CreateShipmentEventRequest
    ): ResponseDto<ShipmentEventResponse> =
        ResponseDto.success(shipmentService.addEvent(shipmentCode, request))

    @RequirePermission(LogisticsPermission.SHIPMENT_READ)
    @GetMapping("/code/{shipmentCode}/events")
    fun listEvents(@PathVariable shipmentCode: String): ResponseDto<List<ShipmentEventResponse>> =
        ResponseDto.success(shipmentService.listEvents(shipmentCode))
}
