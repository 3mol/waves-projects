package cc.miaooo.waves.order.exception

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.exception.BusinessException
import feign.FeignException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException::class)
    fun handleBusinessException(e: BusinessException): ResponseDto<Nothing> =
        ResponseDto.error(e.code, e.message ?: "业务异常")

    @ExceptionHandler(FeignException::class)
    fun handleFeignException(e: FeignException): ResponseDto<Nothing> =
        ResponseDto.error(500, "调用外部服务失败: ${e.message}")

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleValidation(e: MethodArgumentNotValidException): ResponseDto<Nothing> {
        val msg = e.bindingResult.fieldErrors.joinToString("; ") { "${it.field}: ${it.defaultMessage}" }
        return ResponseDto.error(400, msg)
    }
}
