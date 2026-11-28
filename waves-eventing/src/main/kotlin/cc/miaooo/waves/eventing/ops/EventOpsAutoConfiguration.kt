package cc.miaooo.waves.eventing.ops

import cc.miaooo.waves.eventing.dlt.DltArchiveAutoConfiguration
import cc.miaooo.waves.eventing.dlt.DltArchiveStore
import cc.miaooo.waves.eventing.dlt.DltReplayService
import cc.miaooo.waves.eventing.outbox.OutboxAutoConfiguration
import cc.miaooo.waves.eventing.outbox.OutboxRelay
import cc.miaooo.waves.eventing.outbox.OutboxStore
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.AnyNestedCondition
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Conditional
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.ConfigurationCondition.ConfigurationPhase
import org.springframework.web.bind.annotation.RestController

@AutoConfiguration(after = [OutboxAutoConfiguration::class, DltArchiveAutoConfiguration::class])
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(name = ["org.springframework.web.bind.annotation.RestController"])
@ConditionalOnProperty(name = ["waves.eventing.ops.enabled"], havingValue = "true", matchIfMissing = true)
class EventOpsAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(RestController::class)
    @Conditional(AnyEventOpsStoreCondition::class)
    class OpsControllerConfiguration {

        @Bean
        @ConditionalOnMissingBean
        fun eventOpsController(
            outboxStore: ObjectProvider<OutboxStore>,
            outboxRelay: ObjectProvider<OutboxRelay>,
            dltArchiveStore: ObjectProvider<DltArchiveStore>,
            dltReplayService: ObjectProvider<DltReplayService>,
        ): EventOpsController = EventOpsController(
            outboxStore = outboxStore.ifAvailable,
            outboxRelay = outboxRelay.ifAvailable,
            dltArchiveStore = dltArchiveStore.ifAvailable,
            dltReplayService = dltReplayService.ifAvailable,
        )
    }

    internal class AnyEventOpsStoreCondition : AnyNestedCondition(ConfigurationPhase.REGISTER_BEAN) {
        @ConditionalOnBean(OutboxStore::class)
        class HasOutboxStore

        @ConditionalOnBean(DltArchiveStore::class)
        class HasDltArchiveStore
    }
}
