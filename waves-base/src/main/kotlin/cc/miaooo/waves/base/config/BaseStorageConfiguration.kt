package cc.miaooo.waves.base.config

import cc.miaooo.waves.common.storage.LocalObjectStorage
import cc.miaooo.waves.common.storage.ObjectStorage
import cc.miaooo.waves.common.storage.RoutingObjectStorage
import cc.miaooo.waves.common.storage.S3ObjectStorage
import cc.miaooo.waves.common.storage.WavesStorageProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * `waves-base` 对象存储装配：运行期按 `waves.storage.provider` 动态委派，
 * 不使用 `@ConditionalOnProperty`，确保 GraalVM Native Image 构建期不固化驱动。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WavesStorageProperties::class)
class BaseStorageConfiguration {

    @Bean
    fun objectStorage(properties: WavesStorageProperties): ObjectStorage {
        val local = LocalObjectStorage(properties.local.dir)
        val s3 = S3ObjectStorage(properties.s3)
        return RoutingObjectStorage(properties, local, s3)
    }
}
