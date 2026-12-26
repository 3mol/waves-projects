package cc.miaooo.waves.common.exception

import cc.miaooo.waves.common.dto.ResponseDto
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Tags
import org.slf4j.LoggerFactory
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * 统一全局异常处理器（原 8 个服务各自复制、覆盖面互不相同的 GlobalExceptionHandler 的完整版合体），
 * 由 [CommonExceptionHandlingAutoConfiguration] 通过 Spring Boot auto-configuration 注册。
 *
 * 覆盖范围（前两项与下沉前各服务版本行为一致，第三项为补齐的兜底）：
 * - [BusinessException] → `ResponseDto(code, message)`，HTTP 200 + 业务错误码
 * - [MethodArgumentNotValidException]（@Valid 校验失败）→ `ResponseDto(400, "field: message; ...")`
 * - [MissingServletRequestParameterException]（缺少必填请求参数）→ `ResponseDto(400, "缺少必填请求参数: ...")`
 * - 兜底 [Exception] → `ResponseDto(500, "服务器内部错误: ...")`，并记录错误日志
 *
 * 服务需要特殊化时：声明自己的 `@RestControllerAdvice` 并标注**更小**的 `@Order` 值即可按异常粒度覆盖；
 * 或直接声明同类型 bean 整体替换（auto-configuration 上有 `@ConditionalOnMissingBean`）。
 */
@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice
class CommonGlobalExceptionHandler(
    private val meterRegistry: MeterRegistry? = null,
) {

    @ExceptionHandler(BusinessException::class)
    fun handleBusinessException(e: BusinessException): ResponseDto<Nothing> {
        meterRegistry?.counter("waves.http.business.errors", Tags.of("code", e.code.toString()))?.increment()
        return ResponseDto.error(e.code, e.message ?: "业务异常")
    }

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleValidation(e: MethodArgumentNotValidException): ResponseDto<Nothing> {
        val msg = e.bindingResult.fieldErrors.joinToString("; ") { "${it.field}: ${it.defaultMessage}" }
        return ResponseDto.error(400, msg)
    }

    @ExceptionHandler(MissingServletRequestParameterException::class)
    fun handleMissingRequestParameter(e: MissingServletRequestParameterException): ResponseDto<Nothing> =
        ResponseDto.error(400, "缺少必填请求参数: ${e.parameterName}")

    @ExceptionHandler(Exception::class)
    fun handleUnexpected(e: Exception): ResponseDto<Nothing> {
        log.error("未处理的异常", e)
        meterRegistry?.counter("waves.http.unexpected.errors", Tags.of("exception", e.javaClass.simpleName))?.increment()
        return ResponseDto.error(500, "服务器内部错误: ${e.message ?: e.javaClass.simpleName}")
    }

    companion object {
        private val log = LoggerFactory.getLogger(CommonGlobalExceptionHandler::class.java)
    }
}
