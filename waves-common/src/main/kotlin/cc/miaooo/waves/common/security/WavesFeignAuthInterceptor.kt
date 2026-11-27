package cc.miaooo.waves.common.security

import feign.RequestInterceptor
import feign.RequestTemplate

/**
 * OpenFeign 出站认证拦截器（仅当服务引入了 openfeign 时由自动配置激活）：
 *
 * 1. 若当前线程携带网关签发的原始 `X-Waves-Auth-Context`，原样透传（整条同步调用链共享 60s TTL）；
 * 2. 若当前线程仅存在用户 [AuthPrincipal]（如单测场景），重签一份短效 `X-Waves-Auth-Context`；
 * 3. 若当前为无用户上下文的后台执行（Kafka 消费者 / 定时同步）或内部服务上下文，签发 `X-Waves-Internal-Token`。
 */
class WavesFeignAuthInterceptor(
    private val properties: WavesAuthProperties,
    private val serviceName: String,
) : RequestInterceptor {

    override fun apply(template: RequestTemplate) {
        val rawHeader = AuthContextHolder.getRawHeader()
        if (!rawHeader.isNullOrBlank()) {
            template.header(AuthHeaders.HEADER_AUTH_CONTEXT, rawHeader)
            return
        }

        val current = AuthContextHolder.get()
        if (current != null && current.type == PrincipalType.USER) {
            val signed = WavesAuthTokenCodec.sign(
                current,
                properties.internalSecret,
                properties.contextTtlSeconds,
            )
            template.header(AuthHeaders.HEADER_AUTH_CONTEXT, signed)
            return
        }

        val internalPrincipal = AuthPrincipal(
            type = PrincipalType.INTERNAL_SERVICE,
            serviceName = serviceName,
            actAsUser = current?.actAsUser,
        )
        val internalToken = WavesAuthTokenCodec.sign(
            internalPrincipal,
            properties.internalSecret,
            properties.contextTtlSeconds,
        )
        template.header(AuthHeaders.HEADER_INTERNAL_TOKEN, internalToken)
    }
}
