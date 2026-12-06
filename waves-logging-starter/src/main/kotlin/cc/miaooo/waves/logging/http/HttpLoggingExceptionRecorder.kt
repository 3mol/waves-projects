package cc.miaooo.waves.logging.http

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.web.servlet.HandlerExceptionResolver
import org.springframework.web.servlet.ModelAndView

/**
 * 位于异常解析器链首位，仅将异常记录到请求属性并返回 `null`，
 * 不干扰业务服务既有 `@RestControllerAdvice` 等异常处理器的返回结构。
 *
 * 用于解决异常被全局异常处理器消化后，`HandlerInterceptor.afterCompletion`
 * 收到的 `ex` 参数为 `null` 的问题。
 */
class HttpLoggingExceptionRecorder : HandlerExceptionResolver, Ordered {

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE

    override fun resolveException(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any?,
        ex: Exception,
    ): ModelAndView? {
        request.setAttribute(ATTR_CAPTURED_EXCEPTION, ex)
        return null
    }

    companion object {
        const val ATTR_CAPTURED_EXCEPTION = "cc.miaooo.waves.logging.http.CAPTURED_EXCEPTION"
    }
}
