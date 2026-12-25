package cc.miaooo.waves.logging.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.TypeReference
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class WavesLoggingRuntimeHintsTest {

    @Test
    fun `registers logging properties and kafka reflection field hints`() {
        val hints = RuntimeHints()
        WavesLoggingRuntimeHints().registerHints(hints, javaClass.classLoader)

        val propertiesTypes = listOf(
            WavesLoggingProperties::class.java,
            WavesLoggingProperties.HttpLoggingProperties::class.java,
            WavesLoggingProperties.KafkaLoggingProperties::class.java,
        )
        propertiesTypes.forEach { cls ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(cls)
                    .withMemberCategories(
                        MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                        MemberCategory.INVOKE_DECLARED_METHODS,
                        MemberCategory.DECLARED_FIELDS,
                    ),
            ).accepts(hints)
        }

        val kafkaTypes = listOf(
            "org.springframework.kafka.config.AbstractKafkaListenerContainerFactory",
            "org.springframework.kafka.listener.AbstractMessageListenerContainer",
            "org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter",
            "org.springframework.kafka.listener.adapter.HandlerAdapter",
        )
        kafkaTypes.forEach { typeName ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(TypeReference.of(typeName))
                    .withMemberCategory(MemberCategory.DECLARED_FIELDS),
            ).accepts(hints)
        }
    }
}
