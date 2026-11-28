package cc.miaooo.waves.eventing.tracing

import io.micrometer.tracing.Tracer
import io.micrometer.tracing.propagation.Propagator
import org.slf4j.LoggerFactory

/**
 * 跨 Outbox / DLT 异步边界的 W3C `traceparent` 编解码器。
 * 在无 [Tracer] 或 [Propagator] 环境下优雅降级为透传原始 `traceparent` 字符串。
 */
class TraceContextCodec(
    private val tracer: Tracer? = null,
    private val propagator: Propagator? = null,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun captureTraceparent(): String? {
        val ctx = tracer?.currentTraceContext()?.context() ?: return null
        val prop = propagator ?: return null
        val carrier = HashMap<String, String>()
        prop.inject(ctx, carrier) { map, key, value -> map?.put(key, value) }
        return carrier[TRACEPARENT_HEADER]
    }

    fun runWithExtractedParent(
        traceparent: String?,
        spanName: String,
        block: (childTraceparent: String?) -> Unit,
    ) {
        val activeTracer = tracer
        val prop = propagator
        if (activeTracer == null || prop == null || traceparent.isNullOrBlank()) {
            block(traceparent)
            return
        }
        val span = runCatching {
            val carrier = mapOf(TRACEPARENT_HEADER to traceparent)
            prop.extract(carrier) { map, key -> map?.get(key) }.name(spanName).start()
        }.onFailure {
            log.debug("解析 traceparent 失败，退回原值透传: {}", traceparent, it)
        }.getOrNull()

        if (span == null) {
            block(traceparent)
            return
        }

        try {
            activeTracer.withSpan(span).use {
                val childCarrier = HashMap<String, String>()
                prop.inject(span.context(), childCarrier) { map, key, value -> map?.put(key, value) }
                block(childCarrier[TRACEPARENT_HEADER] ?: traceparent)
            }
        } finally {
            span.end()
        }
    }

    companion object {
        const val TRACEPARENT_HEADER = "traceparent"
    }
}
