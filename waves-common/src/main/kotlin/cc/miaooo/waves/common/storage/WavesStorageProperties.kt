package cc.miaooo.waves.common.storage

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 统一对象存储配置（`waves.storage.*`）。
 *
 * 注意：刻意不标注 `@Component`，由使用方服务（`waves-base`、`waves-task`）经
 * `@EnableConfigurationProperties(WavesStorageProperties::class)` 按需启用。
 * 运行期通过 [RoutingObjectStorage] 依据 [provider] 委派，严禁使用 `@ConditionalOnProperty`
 * 固化 Bean（GraalVM Native AOT 兼容要求）。
 */
@ConfigurationProperties(prefix = "waves.storage")
class WavesStorageProperties {
    var provider: String = "local"
    var local: LocalStorageProperties = LocalStorageProperties()
    var s3: S3StorageProperties = S3StorageProperties()
    var maxImageSizeBytes: Long = 20L * 1024 * 1024
    var maxFileSizeBytes: Long = 100L * 1024 * 1024
    var maxVideoSizeBytes: Long = 256L * 1024 * 1024

    fun isS3(): Boolean = provider.trim().equals("s3", ignoreCase = true)
}

class LocalStorageProperties {
    var dir: String = "./data/storage"
}

class S3StorageProperties {
    var endpoint: String = ""
    var publicEndpoint: String = ""
    var publicBaseUrl: String = ""
    var region: String = "us-east-1"
    var accessKey: String = ""
    var secretKey: String = ""
    var publicBucket: String = "waves-public"
    var privateBucket: String = "waves-private"
    var pathStyleAccess: Boolean = true
    var uploadMode: String = "PROXY"
    var nginxProxyPrefix: String = ""
    var autoCreateBuckets: Boolean = true
    var connectTimeoutSeconds: Long = 10L
    var requestTimeoutSeconds: Long = 300L
    var presignExpirySeconds: Long = 900L

    fun effectivePublicEndpoint(): String = publicEndpoint.trim().ifBlank { endpoint.trim() }
}
