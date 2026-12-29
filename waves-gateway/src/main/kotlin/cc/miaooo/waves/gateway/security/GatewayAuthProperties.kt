package cc.miaooo.waves.gateway.security

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "waves.gateway.auth")
class GatewayAuthProperties {
    var enabled: Boolean = true
    var mode: String = "http"
    var authServiceUrl: String = "http://localhost:8092"
    var internalSecret: String = "waves-dev-internal-secret-change-in-prod-32bytes"
    var contextTtlSeconds: Long = 60L
    var sessionTtlSeconds: Long = 28_800L
    var slidingRenewThresholdSeconds: Long = 1_800L
    var authzCacheTtlSeconds: Long = 1_800L
    var whiteListPaths: List<String> = listOf(
        "/api/auth/login",
        "/api/auth/logout",
        "/api/demo/status",
        "/actuator/**",
    )
    var publicReadOnlyPaths: List<String> = listOf(
        "/api/base/assets/public/**",
    )
    var forbiddenExternalPaths: List<String> = listOf(
        "/api/auth/internal/**",
        "/api/iam/internal/**",
    )
}
