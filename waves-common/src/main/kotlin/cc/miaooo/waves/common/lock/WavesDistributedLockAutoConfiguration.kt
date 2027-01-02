package cc.miaooo.waves.common.lock

import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import org.springframework.data.redis.core.StringRedisTemplate

/**
 * 轻量分布式锁自动配置。
 *
 * - 顶层配置类不直接引用任何 Redis 类，确保无 Redis 依赖的服务（如 `waves-base`、`waves-trade`、`waves-task`）
 *   不会触发 `NoClassDefFoundError`；
 * - 始终注册唯一 [DistributedLock] Bean（[AdaptiveDistributedLock]），严禁 `@ConditionalOnProperty`，
 *   以兼容 GraalVM Native Image AOT。
 */
@AutoConfiguration
@EnableConfigurationProperties(WavesDistributedLockProperties::class)
class WavesDistributedLockAutoConfiguration {

    @Bean
    @Primary
    @ConditionalOnMissingBean(name = ["wavesDistributedLock"])
    fun wavesDistributedLock(
        properties: WavesDistributedLockProperties,
        meterRegistryProvider: ObjectProvider<MeterRegistry>,
        redisLockBackendProvider: ObjectProvider<RedisLockBackend>,
    ): DistributedLock = AdaptiveDistributedLock(
        properties = properties,
        localLock = LocalDistributedLock(
            properties = properties,
            meterRegistry = meterRegistryProvider.ifAvailable,
        ),
        redisLock = redisLockBackendProvider.ifAvailable,
    )

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = ["org.springframework.data.redis.core.StringRedisTemplate"])
    class RedisDistributedLockConfiguration {

        @Bean
        @ConditionalOnMissingBean(RedisLockBackend::class)
        fun wavesRedisDistributedLock(
            redisTemplateProvider: ObjectProvider<StringRedisTemplate>,
            properties: WavesDistributedLockProperties,
            meterRegistryProvider: ObjectProvider<MeterRegistry>,
        ): RedisLockBackend = RedisDistributedLock(
            redisTemplateProvider = redisTemplateProvider,
            properties = properties,
            meterRegistry = meterRegistryProvider.ifAvailable,
        )
    }
}
