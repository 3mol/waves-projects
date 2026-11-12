package cc.miaooo.waves.task.exception

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.exception.BusinessException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * 统一异常约定：BusinessException 转 ResponseDto（HTTP 200 + 业务错误码），
 * 模式与 waves-order 的 GlobalExceptionHandler 一致。
 */
@RestControllerAdvice
class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException::class)
    fun handleBusinessException(e: BusinessException): ResponseDto<Nothing> =
        ResponseDto.error(e.code, e.message ?: "业务异常")

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleValidation(e: MethodArgumentNotValidException): ResponseDto<Nothing> {
        val msg = e.bindingResult.fieldErrors.joinToString("; ") { "${it.field}: ${it.defaultMessage}" }
        return ResponseDto.error(400, msg)
    }
}
