package cc.miaooo.waves.logistics.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.logistics.dto.CreateFreightTemplateRequest
import cc.miaooo.waves.logistics.dto.FreightTemplateResponse
import cc.miaooo.waves.logistics.dto.UpdateFreightTemplateRequest
import cc.miaooo.waves.logistics.security.LogisticsPermission
import cc.miaooo.waves.logistics.security.RequirePermission
import cc.miaooo.waves.logistics.service.FreightTemplateService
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
@RequestMapping("/api/freight-template")
class FreightTemplateController(private val freightTemplateService: FreightTemplateService) {

    @RequirePermission(LogisticsPermission.FREIGHT_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateFreightTemplateRequest): ResponseDto<FreightTemplateResponse> =
        ResponseDto.success(freightTemplateService.create(request))

    @RequirePermission(LogisticsPermission.FREIGHT_WRITE)
    @PutMapping("/code/{freightTemplateCode}")
    fun update(
        @PathVariable freightTemplateCode: String,
        @RequestBody request: UpdateFreightTemplateRequest
    ): ResponseDto<FreightTemplateResponse> =
        ResponseDto.success(freightTemplateService.update(freightTemplateCode, request))

    @RequirePermission(LogisticsPermission.FREIGHT_READ)
    @GetMapping("/code/{freightTemplateCode}")
    fun getByCode(@PathVariable freightTemplateCode: String): ResponseDto<FreightTemplateResponse> =
        ResponseDto.success(freightTemplateService.getByCode(freightTemplateCode))

    @RequirePermission(LogisticsPermission.FREIGHT_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<FreightTemplateResponse>> =
        ResponseDto.success(freightTemplateService.list(PageRequest.of(page, size)))

    @RequirePermission(LogisticsPermission.FREIGHT_READ)
    @GetMapping("/by-channel/{channelCode}")
    fun listByChannel(@PathVariable channelCode: String): ResponseDto<List<FreightTemplateResponse>> =
        ResponseDto.success(freightTemplateService.listByChannel(channelCode))
}
