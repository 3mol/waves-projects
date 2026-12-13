package cc.miaooo.waves.base.controller

import cc.miaooo.waves.base.dto.CreateExchangeRateRequest
import cc.miaooo.waves.base.dto.ExchangeRateResponse
import cc.miaooo.waves.base.dto.ResolvedExchangeRateResponse
import cc.miaooo.waves.base.dto.UpdateExchangeRateRequest
import cc.miaooo.waves.base.security.BaseDomainPermission
import cc.miaooo.waves.base.security.RequirePermission
import cc.miaooo.waves.base.service.ExchangeRateService
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import org.springframework.data.domain.PageRequest
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

/**
 * 汇率主数据接口。网关已有 base-service 路由（`Path=/api/base/`前缀通配）统一转发到本服务，无需新增路由。
 */
@RestController
@RequestMapping("/api/base/exchange-rates")
class ExchangeRateController(
    private val exchangeRateService: ExchangeRateService,
) {

    @RequirePermission(BaseDomainPermission.EXCHANGE_RATE_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) fromCurrency: String?,
        @RequestParam(required = false) toCurrency: String?,
        @RequestParam(required = false) status: Int?,
    ): ResponseDto<PageResponse<ExchangeRateResponse>> {
        return ResponseDto.success(
            exchangeRateService.list(PageRequest.of(page, size), fromCurrency, toCurrency, status),
        )
    }

    // from / to 不设为 Spring 必填：缺参时交给 Service 返回汇率域错误码 9109，而不是落进兜底处理器报 500；
    // asOf 显式固定 ISO 格式（yyyy-MM-dd），避免依赖 JVM 默认区域设置的短日期样式，与 Feign 客户端约定保持一致
    @RequirePermission(BaseDomainPermission.EXCHANGE_RATE_READ)
    @GetMapping("/resolve")
    fun resolve(
        @RequestParam(name = "from", required = false) from: String?,
        @RequestParam(name = "to", required = false) to: String?,
        @RequestParam(name = "asOf", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) asOf: LocalDate? = null,
    ): ResponseDto<ResolvedExchangeRateResponse> {
        return ResponseDto.success(exchangeRateService.resolveRate(from, to, asOf ?: LocalDate.now()))
    }

    @RequirePermission(BaseDomainPermission.EXCHANGE_RATE_WRITE)
    @PostMapping
    fun create(@RequestBody request: CreateExchangeRateRequest): ResponseDto<ExchangeRateResponse> {
        return ResponseDto.success(exchangeRateService.create(request))
    }

    @RequirePermission(BaseDomainPermission.EXCHANGE_RATE_WRITE)
    @PutMapping("/{id}")
    fun update(
        @PathVariable id: Long,
        @RequestBody request: UpdateExchangeRateRequest,
    ): ResponseDto<ExchangeRateResponse> {
        return ResponseDto.success(exchangeRateService.update(id, request))
    }
}
