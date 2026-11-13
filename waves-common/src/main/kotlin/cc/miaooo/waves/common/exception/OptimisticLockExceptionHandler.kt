package cc.miaooo.waves.common.exception

import cc.miaooo.waves.common.dto.ResponseDto
import org.slf4j.LoggerFactory
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.orm.ObjectOptimisticLockingFailureException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * 乐观锁冲突（db profile 下 @Version 命中 [ObjectOptimisticLockingFailureException]）
 * → `ResponseDto(CONCURRENT_CONFLICT, "并发冲突，请重试: ...")`。
 *
 * 修复 #23：此前该异常不是 [BusinessException]，无对应 handler，
 * 客户端收到裸 500 且无从判断可重试。现在映射为结构化可重试业务响应
 * （HTTP 200 + 业务码 [BusinessException.CONCURRENT_CONFLICT]）。
 *
 * 独立成类、由 [CommonExceptionHandlingAutoConfiguration] 在类路径存在 spring-orm 时注册
 * （与 [FeignClientExceptionHandler] 同一模式）：
 * waves-common 对 spring-orm 是 optional 依赖，若并入
 * [CommonGlobalExceptionHandler] 会在缺少该 jar 的使用方上触发 NoClassDefFoundError。
 *
 * `@Order` 取 `LOWEST_PRECEDENCE - 1`（比 [CommonGlobalExceptionHandler] 更高优先级）：
 * 否则会被兜底 [Exception] 处理器错误地包装成「服务器内部错误」。
 */
@Order(Ordered.LOWEST_PRECEDENCE - 1)
@RestControllerAdvice
class OptimisticLockExceptionHandler {

    @ExceptionHandler(ObjectOptimisticLockingFailureException::class)
    fun handleOptimisticLockingFailure(e: ObjectOptimisticLockingFailureException): ResponseDto<Nothing> {
        log.warn("乐观锁冲突（可重试）: {}", e.message)
        return ResponseDto.error(
            BusinessException.CONCURRENT_CONFLICT,
            "并发冲突，操作未生效，请重试: ${e.message ?: e.javaClass.simpleName}"
        )
    }

    companion object {
        private val log = LoggerFactory.getLogger(OptimisticLockExceptionHandler::class.java)
    }
}
