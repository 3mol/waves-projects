package cc.miaooo.waves.eventing.flyway

import cc.miaooo.waves.eventing.dlt.DltArchiveProperties
import cc.miaooo.waves.eventing.ops.EventOpsProperties
import cc.miaooo.waves.eventing.ops.EventOpsServiceMetadata
import cc.miaooo.waves.eventing.outbox.OutboxProperties
import org.apache.kafka.common.serialization.ByteArrayDeserializer
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class WavesEventingRuntimeHintsTest {

    @Test
    fun `registers flyway migration resources and eventing properties hints`() {
        val hints = RuntimeHints()
        WavesEventingRuntimeHints().registerHints(hints, javaClass.classLoader)

        assertThat(
            RuntimeHintsPredicates.resource()
                .forResource("db/migration/waves-eventing/outbox/V1__create_outbox_event.sql"),
        ).accepts(hints)

        listOf(
            OutboxProperties::class.java,
            DltArchiveProperties::class.java,
            EventOpsProperties::class.java,
            EventOpsServiceMetadata::class.java,
        ).forEach { cls ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(cls)
                    .withMemberCategories(
                        MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                        MemberCategory.INVOKE_DECLARED_METHODS,
                        MemberCategory.DECLARED_FIELDS,
                    ),
            ).accepts(hints)
        }

        listOf(
            StringSerializer::class.java,
            StringDeserializer::class.java,
            ByteArraySerializer::class.java,
            ByteArrayDeserializer::class.java,
        ).forEach { cls ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(cls)
                    .withMemberCategories(
                        MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS,
                        MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                    ),
            ).accepts(hints)
        }
    }
}
