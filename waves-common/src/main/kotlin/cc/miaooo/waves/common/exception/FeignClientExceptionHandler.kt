package cc.miaooo.waves.common.exception

import cc.miaooo.waves.common.dto.ResponseDto
import feign.FeignException
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Tags
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * Feign 调用异常 → `ResponseDto(500, "调用外部服务失败: ...")`，
 * 行为与下沉前 waves-order / purchase / inventory / transfer 各服务本地版本一致。
 *
 * 独立成类、由 [CommonExceptionHandlingAutoConfiguration] 在类路径存在 feign-core 时注册：
 * goods / settlement / logistics 等服务没有 openfeign 依赖，若与
 * [CommonGlobalExceptionHandler] 合并成一个类，会在这些服务上因缺类触发 NoClassDefFoundError。
 *
 * `@Order` 取 `LOWEST_PRECEDENCE - 1`（比 [CommonGlobalExceptionHandler] 更高优先级）：
 * [CommonGlobalExceptionHandler] 有兜底 [Exception] 处理器，
 * FeignException 若先被兜底命中会被错误地包装成「服务器内部错误」。
 */
@Order(Ordered.LOWEST_PRECEDENCE - 1)
@RestControllerAdvice
class FeignClientExceptionHandler(
    private val meterRegistry: MeterRegistry? = null,
) {

    @ExceptionHandler(FeignException::class)
    fun handleFeignException(e: FeignException): ResponseDto<Nothing> {
        meterRegistry?.counter("waves.http.unexpected.errors", Tags.of("exception", "FeignException"))?.increment()
        return ResponseDto.error(500, "调用外部服务失败: ${e.message}")
    }
}
