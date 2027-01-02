package cc.miaooo.waves.gateway.ops

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration

@ConfigurationProperties(prefix = "waves.gateway.ops")
class GatewayOpsProperties {
    /** 探测单个下游 `/api/ops/<service>/metadata` 的超时时间（毫秒）。 */
    var probeTimeoutMs: Long = 3_000L
}

@Configuration
@EnableConfigurationProperties(GatewayOpsProperties::class)
class GatewayOpsConfiguration
