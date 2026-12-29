package cc.miaooo.waves.common.security

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "waves.auth")
class WavesAuthProperties {
    var enforce: Boolean = false
    var requireAnnotationByDefault: Boolean = false
    var internalSecret: String = "waves-dev-internal-secret-change-in-prod-32bytes"
    var contextTtlSeconds: Long = 60L
    var authServiceUrl: String = "http://localhost:8092"
    var publicPaths: List<String> = listOf(
        "/actuator/**",
        "/api/auth/login",
        "/api/auth/logout",
        "/api/base/assets/public/**",
        "/error",
    )
    var internalPaths: List<String> = listOf(
        "/api/auth/internal/**",
        "/api/iam/internal/**",
    )
    var permissionReport: PermissionReportProperties = PermissionReportProperties()
}

class PermissionReportProperties {
    var enabled: Boolean = true
    var initialDelayMs: Long = 1000L
    var retryInitialDelayMs: Long = 2000L
    var retryMaxDelayMs: Long = 30000L
    var maxAttempts: Int = 20
    var scanPackages: List<String> = emptyList()
}
