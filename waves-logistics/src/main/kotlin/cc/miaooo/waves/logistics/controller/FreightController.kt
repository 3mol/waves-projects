package cc.miaooo.waves.logistics.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.logistics.dto.CalculateFreightRequest
import cc.miaooo.waves.logistics.dto.FreightResponse
import cc.miaooo.waves.logistics.security.LogisticsPermission
import cc.miaooo.waves.logistics.security.RequirePermission
import cc.miaooo.waves.logistics.service.FreightCalculationService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/freight")
class FreightController(private val freightCalculationService: FreightCalculationService) {

    @RequirePermission(LogisticsPermission.FREIGHT_READ)
    @PostMapping("/calculate")
    fun calculate(@Valid @RequestBody request: CalculateFreightRequest): ResponseDto<FreightResponse> =
        ResponseDto.success(freightCalculationService.calculate(request))
}
