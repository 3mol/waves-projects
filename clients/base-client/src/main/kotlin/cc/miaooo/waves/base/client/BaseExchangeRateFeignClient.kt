package cc.miaooo.waves.base.client

import cc.miaooo.waves.base.client.dto.ResolvedExchangeRateClientResponse
import cc.miaooo.waves.common.dto.ResponseDto
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import java.time.LocalDate

/**
 * waves-base 汇率解析客户端：按业务日期解析 `from -> to` 的生效汇率（供采购 / 物流 / 结算折算本位币）。
 */
@FeignClient(
    name = "waves-base",
    contextId = "baseExchangeRateFeignClient",
    url = "\${base.service.url:http://waves-base:8080}",
)
interface BaseExchangeRateFeignClient {

    // asOf 必须显式固定为 ISO 格式：不加 @DateTimeFormat 时 OpenFeign 按 JVM 默认区域设置的短日期样式序列化
    // （zh_CN 得到 2026/6/1，en_US 得到 6/1/26），与服务端解析结果随部署环境漂移
    @GetMapping("/api/base/exchange-rates/resolve")
    fun resolveRate(
        @RequestParam("from") from: String,
        @RequestParam("to") to: String,
        @RequestParam(name = "asOf", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        asOf: LocalDate? = null,
    ): ResponseDto<ResolvedExchangeRateClientResponse>
}
