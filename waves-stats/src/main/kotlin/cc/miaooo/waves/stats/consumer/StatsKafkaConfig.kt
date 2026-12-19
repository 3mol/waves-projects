package cc.miaooo.waves.stats.consumer

import cc.miaooo.waves.stats.translator.StatsTranslationSupport.STATS_ZONE
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory
import org.springframework.kafka.core.ConsumerFactory
import org.springframework.kafka.listener.CommonErrorHandler
import java.time.Clock

/**
 * 统计中心 Kafka 微批监听基础设施配置：
 * - 提供 `Asia/Shanghai` 业务时区 [Clock]；
 * - 启用 Batch Listener（配合 `max-poll-records=200` 与 `idleBetweenPolls` 窗口合并写）；
 * - 复用 `waves-eventing` 自动装配的 [CommonErrorHandler]（含 `MeteredDeadLetterPublishingRecoverer`）。
 */
@Configuration
class StatsKafkaConfig {

    @Bean
    @ConditionalOnMissingBean
    fun statsClock(): Clock = Clock.system(STATS_ZONE)

    @Bean(BATCH_CONTAINER_FACTORY)
    @ConditionalOnBean(ConsumerFactory::class)
    fun statsBatchKafkaListenerContainerFactory(
        consumerFactory: ConsumerFactory<Any, Any>,
        commonErrorHandlerProvider: ObjectProvider<CommonErrorHandler>,
        @Value("\${waves.stats.consumer.idle-between-polls-ms:250}") idleBetweenPollsMs: Long,
    ): ConcurrentKafkaListenerContainerFactory<Any, Any> =
        ConcurrentKafkaListenerContainerFactory<Any, Any>().apply {
            setConsumerFactory(consumerFactory)
            isBatchListener = true
            containerProperties.idleBetweenPolls = idleBetweenPollsMs
            commonErrorHandlerProvider.ifAvailable?.let { setCommonErrorHandler(it) }
        }

    companion object {
        const val BATCH_CONTAINER_FACTORY = "statsBatchKafkaListenerContainerFactory"
    }
}
