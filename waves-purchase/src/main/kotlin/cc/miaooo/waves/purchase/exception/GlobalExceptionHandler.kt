package cc.miaooo.waves.purchase.exception

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.exception.BusinessException
import feign.FeignException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException::class)
    fun handleBusinessException(e: BusinessException): ResponseDto<Nothing> {
        return ResponseDto.error(e.code, e.message ?: "业务异常")
    }

    @ExceptionHandler(FeignException::class)
    fun handleFeignException(e: FeignException): ResponseDto<Nothing> {
        return ResponseDto.error(
            500,
            "调用外部服务失败: ${e.message}"
        )
    }
}
