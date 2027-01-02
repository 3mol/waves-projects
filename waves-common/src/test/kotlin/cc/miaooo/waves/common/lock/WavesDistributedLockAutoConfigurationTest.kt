package cc.miaooo.waves.common.lock

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.StringRedisTemplate

class WavesDistributedLockAutoConfigurationTest {

    private val contextRunner = ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(WavesDistributedLockAutoConfiguration::class.java))

    @Test
    fun `falls back to LocalDistributedLock when redis template is missing`() {
        contextRunner
            .withPropertyValues("waves.lock.enabled=true")
            .run { ctx ->
                val lock = ctx.getBean(DistributedLock::class.java) as AdaptiveDistributedLock
                assertThat(lock.activeDelegate()).isInstanceOf(LocalDistributedLock::class.java)
            }
    }

    @Test
    fun `falls back to LocalDistributedLock when disabled even if redis template exists`() {
        contextRunner
            .withUserConfiguration(FakeRedisConfig::class.java)
            .withPropertyValues("waves.lock.enabled=false")
            .run { ctx ->
                val lock = ctx.getBean(DistributedLock::class.java) as AdaptiveDistributedLock
                assertThat(lock.activeDelegate()).isInstanceOf(LocalDistributedLock::class.java)
            }
    }

    @Test
    fun `routes to RedisDistributedLock when enabled and redis template exists`() {
        contextRunner
            .withUserConfiguration(FakeRedisConfig::class.java)
            .withPropertyValues("waves.lock.enabled=true")
            .run { ctx ->
                val lock = ctx.getBean(DistributedLock::class.java) as AdaptiveDistributedLock
                assertThat(lock.activeDelegate()).isInstanceOf(RedisDistributedLock::class.java)
            }
    }

    @Configuration(proxyBeanMethods = false)
    class FakeRedisConfig {
        @Bean
        fun stringRedisTemplate(): StringRedisTemplate = mock(StringRedisTemplate::class.java)
    }
}
