package cc.miaooo.waves.logistics.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.logistics.dto.CreateLogisticsChannelRequest
import cc.miaooo.waves.logistics.dto.LogisticsChannelResponse
import cc.miaooo.waves.logistics.dto.UpdateLogisticsChannelRequest
import cc.miaooo.waves.logistics.security.LogisticsPermission
import cc.miaooo.waves.logistics.security.RequirePermission
import cc.miaooo.waves.logistics.service.LogisticsChannelService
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
@RequestMapping("/api/logistics-channel")
class LogisticsChannelController(private val channelService: LogisticsChannelService) {

    @RequirePermission(LogisticsPermission.CHANNEL_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateLogisticsChannelRequest): ResponseDto<LogisticsChannelResponse> =
        ResponseDto.success(channelService.create(request))

    @RequirePermission(LogisticsPermission.CHANNEL_WRITE)
    @PutMapping("/code/{channelCode}")
    fun update(
        @PathVariable channelCode: String,
        @RequestBody request: UpdateLogisticsChannelRequest
    ): ResponseDto<LogisticsChannelResponse> =
        ResponseDto.success(channelService.update(channelCode, request))

    @RequirePermission(LogisticsPermission.CHANNEL_READ)
    @GetMapping("/code/{channelCode}")
    fun getByCode(@PathVariable channelCode: String): ResponseDto<LogisticsChannelResponse> =
        ResponseDto.success(channelService.getByCode(channelCode))

    @RequirePermission(LogisticsPermission.CHANNEL_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<LogisticsChannelResponse>> =
        ResponseDto.success(channelService.list(PageRequest.of(page, size)))
}
