package cc.miaooo.waves.logging.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 入口请求与 Kafka 监听日志配置属性。
 */
@ConfigurationProperties(prefix = "waves.logging")
class WavesLoggingProperties {
    var enabled: Boolean = true
    var maxPayloadLength: Int = 2048
    var sensitiveFields: List<String> = DEFAULT_SENSITIVE_FIELDS
    var http: HttpLoggingProperties = HttpLoggingProperties()
    var kafka: KafkaLoggingProperties = KafkaLoggingProperties()

    class HttpLoggingProperties {
        var enabled: Boolean = true
        var excludeActuator: Boolean = true
        var excludePaths: List<String> = DEFAULT_EXCLUDE_PATHS
        var additionalExcludePaths: List<String> = emptyList()
        var includeParams: Boolean = true
        var includeBody: Boolean = true
    }

    class KafkaLoggingProperties {
        var enabled: Boolean = true
        var excludeTopics: List<String> = emptyList()
        var includePayload: Boolean = true
    }

    companion object {
        val DEFAULT_SENSITIVE_FIELDS: List<String> = listOf(
            "password",
            "oldPassword",
            "newPassword",
            "confirmPassword",
            "secret",
            "token",
            "accessToken",
            "refreshToken",
            "authorization",
            "cookie",
            "apiKey",
            "clientSecret",
            "privateKey",
        )

        val DEFAULT_EXCLUDE_PATHS: List<String> = listOf(
            "/actuator",
            "/actuator/**",
            "/error",
            "/favicon.ico",
            "/swagger-ui/**",
            "/v3/api-docs/**",
            "/webjars/**",
        )
    }
}
