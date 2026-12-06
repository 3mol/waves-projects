package cc.miaooo.waves.logging.http

import cc.miaooo.waves.logging.config.WavesLoggingProperties
import cc.miaooo.waves.logging.support.HttpPathExclusionMatcher
import cc.miaooo.waves.logging.support.LogPayloadFormatter
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.util.ClassUtils
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.util.ContentCachingRequestWrapper
import org.springframework.web.util.WebUtils
import java.time.Clock
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * HTTP 控制器入口日志拦截器：以目标 Controller 类作为 Logger 打印请求时间、路径、
 * 参数、请求体、响应状态码、耗时及异常信息（包含被全局异常处理器消化后的异常）。
 */
class HttpRequestLoggingInterceptor(
    private val properties: WavesLoggingProperties,
    private val pathMatcher: HttpPathExclusionMatcher,
    private val formatter: LogPayloadFormatter,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val nanoTimeSupplier: () -> Long = System::nanoTime,
) : HandlerInterceptor {

    override fun preHandle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any,
    ): Boolean {
        if (handler !is HandlerMethod) return true
        val path = HttpPathExclusionMatcher.resolveRequestPath(request)
        if (pathMatcher.isExcluded(path)) return true

        if (request.getAttribute(ATTR_START_NANOS) == null) {
            request.setAttribute(ATTR_START_NANOS, nanoTimeSupplier())
            request.setAttribute(ATTR_REQUEST_TIME, clock.instant())
        }
        return true
    }

    override fun afterCompletion(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: Any,
        ex: Exception?,
    ) {
        if (handler !is HandlerMethod) return
        val startNanos = request.getAttribute(ATTR_START_NANOS) as? Long ?: return
        val requestTime = request.getAttribute(ATTR_REQUEST_TIME) as? Instant ?: clock.instant()

        runCatching {
            logRequest(request, response, handler, ex, startNanos, requestTime)
        }
    }

    private fun logRequest(
        request: HttpServletRequest,
        response: HttpServletResponse,
        handler: HandlerMethod,
        ex: Exception?,
        startNanos: Long,
        requestTime: Instant,
    ) {
        val targetClass = ClassUtils.getUserClass(handler.beanType)
        val targetLogger = LoggerFactory.getLogger(targetClass)
        val capturedEx = request.getAttribute(HttpLoggingExceptionRecorder.ATTR_CAPTURED_EXCEPTION) as? Throwable
        val effectiveEx = ex ?: capturedEx

        val enabled = when {
            ex != null -> targetLogger.isErrorEnabled
            effectiveEx != null -> targetLogger.isWarnEnabled
            else -> targetLogger.isInfoEnabled
        }
        if (!enabled) return

        val durationMs = TimeUnit.NANOSECONDS.toMillis((nanoTimeSupplier() - startNanos).coerceAtLeast(0L))
        val path = HttpPathExclusionMatcher.resolveRequestPath(request)
        val handlerName = "${targetClass.simpleName}#${handler.method.name}"
        val formattedTime = formatter.formatTime(requestTime, clock.zone)

        val parts = mutableListOf(
            "method=${request.method}",
            "path=$path",
            "handler=$handlerName",
            "status=${response.status}",
            "requestTime=$formattedTime",
            "durationMs=$durationMs",
        )

        if (effectiveEx == null) {
            parts.add("outcome=OK")
        } else {
            parts.add("outcome=ERROR")
            parts.add("exception=${effectiveEx.javaClass.simpleName}")
            parts.add("errorMsg=${formatter.sanitizeMessage(effectiveEx.message)}")
        }

        if (properties.http.includeParams) {
            parts.add("params=${formatter.formatParams(request.parameterMap)}")
        }

        if (properties.http.includeBody) {
            val bodyText = resolveBodyText(request)
            parts.add("body=$bodyText")
        }

        val message = "HTTP IN | ${parts.joinToString(" ")}"
        when {
            ex != null -> targetLogger.error(message, ex)
            effectiveEx != null -> targetLogger.warn(message)
            else -> targetLogger.info(message)
        }
    }

    private fun resolveBodyText(request: HttpServletRequest): String {
        if (LogPayloadFormatter.isMultipartOrBinary(request.contentType)) {
            return formatter.formatHttpBody(request.contentType, null, request.characterEncoding, false)
        }
        val wrapper = WebUtils.getNativeRequest(request, ContentCachingRequestWrapper::class.java)
        val bytes = wrapper?.contentAsByteArray
        val cacheLimit = request.getAttribute(HttpBodyCachingFilter.ATTR_BODY_CACHE_LIMIT) as? Int
        val truncatedByCache = bytes != null && cacheLimit != null && bytes.size >= cacheLimit
        return formatter.formatHttpBody(request.contentType, bytes, request.characterEncoding, truncatedByCache)
    }

    companion object {
        const val ATTR_START_NANOS = "cc.miaooo.waves.logging.http.START_NANOS"
        const val ATTR_REQUEST_TIME = "cc.miaooo.waves.logging.http.REQUEST_TIME"
    }
}
