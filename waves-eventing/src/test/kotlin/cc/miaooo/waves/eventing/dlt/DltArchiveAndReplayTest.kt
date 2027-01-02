package cc.miaooo.waves.eventing.dlt

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.eventing.flyway.DltSchemaMigrator
import cc.miaooo.waves.eventing.flyway.EventingFlywayAutoConfiguration
import cc.miaooo.waves.eventing.kafka.EventingInfrastructureAutoConfiguration
import cc.miaooo.waves.eventing.kafka.RawJsonKafkaSender
import cc.miaooo.waves.eventing.outbox.OutboxRelay
import cc.miaooo.waves.eventing.tracing.TraceContextCodec
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.tracing.CurrentTraceContext
import io.micrometer.tracing.Span
import io.micrometer.tracing.TraceContext
import io.micrometer.tracing.Tracer
import io.micrometer.tracing.propagation.Propagator
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.header.internals.RecordHeader
import org.apache.kafka.common.header.internals.RecordHeaders
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.kafka.core.ConsumerFactory
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
import org.springframework.kafka.core.DefaultKafkaProducerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.core.ProducerFactory
import org.springframework.kafka.support.KafkaHeaders
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.function.Supplier

class DltArchiveAndReplayTest {

    private lateinit var store: JdbcDltArchiveStore
    private lateinit var listener: DltArchiveListener
    private lateinit var kafkaTemplate: KafkaTemplate<String, String>
    private lateinit var meterRegistry: SimpleMeterRegistry
    private lateinit var replayService: DltReplayService

    @Suppress("UNCHECKED_CAST")
    private fun anyProducerRecord(): ProducerRecord<String, String> =
        any(ProducerRecord::class.java) as? ProducerRecord<String, String>
            ?: ProducerRecord("p", "k", "v")

    @Suppress("UNCHECKED_CAST")
    @BeforeEach
    fun setUp() {
        val dbName = "dlt_unit_${UUID.randomUUID()}"
        val ds = DriverManagerDataSource(
            "jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "sa",
            "",
        )
        DltSchemaMigrator(ds).migrate()
        store = JdbcDltArchiveStore(JdbcTemplate(ds))
        listener = DltArchiveListener(store = store, serviceConsumerGroup = "waves-inventory")
        kafkaTemplate = mock(KafkaTemplate::class.java) as KafkaTemplate<String, String>
        meterRegistry = SimpleMeterRegistry()
        replayService = DltReplayService(
            store = store,
            rawSender = RawJsonKafkaSender(kafkaTemplate),
            traceContextCodec = TraceContextCodec(),
            meterRegistry = meterRegistry,
        )
    }

    private fun intBytes(v: Int): ByteArray = ByteBuffer.allocate(Int.SIZE_BYTES).putInt(v).array()
    private fun longBytes(v: Long): ByteArray = ByteBuffer.allocate(Long.SIZE_BYTES).putLong(v).array()

    @Test
    fun `archives poison-pill bytes safely, skips other consumer groups, and ignores duplicates`() {
        // 1. 来自另一个消费组 (waves-transfer) 的 ShipmentCompleted-dlt 应被 waves-inventory 跳过
        val otherGroupHeaders = RecordHeaders().apply {
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC, "ShipmentCompleted".toByteArray(StandardCharsets.UTF_8)))
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_PARTITION, intBytes(0)))
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_OFFSET, longBytes(10L)))
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_CONSUMER_GROUP, "waves-transfer".toByteArray(StandardCharsets.UTF_8)))
        }
        val otherGroupRec = ConsumerRecord(
            "ShipmentCompleted-dlt",
            0,
            0L,
            0L,
            org.apache.kafka.common.record.TimestampType.CREATE_TIME,
            0,
            0,
            "MPS-1",
            """{"eventId":"evt-other"}""".toByteArray(StandardCharsets.UTF_8),
            otherGroupHeaders,
            java.util.Optional.empty(),
        )
        listener.onDltRecord(otherGroupRec)
        assertThat(store.list(null, null, 0, 20).total).isEqualTo(0L)

        // 2. 本组非 JSON 毒丸字节流应安全归档且不抛异常
        val poisonHeaders = RecordHeaders().apply {
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC, "ShipmentCompleted".toByteArray(StandardCharsets.UTF_8)))
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_PARTITION, intBytes(1)))
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_OFFSET, longBytes(42L)))
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_CONSUMER_GROUP, "waves-inventory".toByteArray(StandardCharsets.UTF_8)))
            add(RecordHeader(KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN, "com.fasterxml.jackson.core.JsonParseException".toByteArray(StandardCharsets.UTF_8)))
            add(RecordHeader(KafkaHeaders.DLT_EXCEPTION_MESSAGE, "Unexpected character".toByteArray(StandardCharsets.UTF_8)))
            add(RecordHeader(KafkaHeaders.DLT_EXCEPTION_STACKTRACE, "stack...".toByteArray(StandardCharsets.UTF_8)))
        }
        val poisonBytes = "{not-valid-json".toByteArray(StandardCharsets.UTF_8)
        val poisonRec = ConsumerRecord(
            "ShipmentCompleted-dlt",
            1,
            3L,
            0L,
            org.apache.kafka.common.record.TimestampType.CREATE_TIME,
            0,
            0,
            "MPS-POISON",
            poisonBytes,
            poisonHeaders,
            java.util.Optional.empty(),
        )
        listener.onDltRecord(poisonRec)
        // 同 origin 二次投递应幂等跳过
        listener.onDltRecord(poisonRec)

        val page = store.list(DltStatus.OPEN, "ShipmentCompleted", 0, 20)
        assertThat(page.total).isEqualTo(1L)
        val saved = page.content.single()
        assertThat(saved.originalTopic).isEqualTo("ShipmentCompleted")
        assertThat(saved.originalPartition).isEqualTo(1)
        assertThat(saved.originalOffset).isEqualTo(42L)
        assertThat(saved.consumerGroup).isEqualTo("waves-inventory")
        assertThat(saved.eventId).isNull()
        assertThat(saved.eventKey).isEqualTo("MPS-POISON")
        assertThat(saved.payloadJson).isEqualTo("{not-valid-json")
        assertThat(saved.exceptionClass).isEqualTo("com.fasterxml.jackson.core.JsonParseException")
        assertThat(saved.status).isEqualTo(DltStatus.OPEN)
        assertThat(store.countOpenByOriginalTopic("ShipmentCompleted")).isEqualTo(1L)
    }

    @Test
    fun `replay strips kafka_dlt headers, preserves __TypeId__ and traceparent, and blocks IGNORED records`() {
        val tracer = mock(Tracer::class.java)
        val currentTraceContext = mock(CurrentTraceContext::class.java)
        val propagator = mock(Propagator::class.java)
        val childSpan = mock(Span::class.java)
        val childCtx = mock(TraceContext::class.java)
        val spanBuilder = mock(Span.Builder::class.java)

        `when`(tracer.currentTraceContext()).thenReturn(currentTraceContext)
        `when`(propagator.extract(any(), any<Propagator.Getter<Any>>())).thenReturn(spanBuilder)
        `when`(spanBuilder.name(any<String>() ?: "op")).thenReturn(spanBuilder)
        `when`(spanBuilder.start()).thenReturn(childSpan)
        `when`(childSpan.context()).thenReturn(childCtx)
        `when`(tracer.withSpan(childSpan)).thenReturn(Tracer.SpanInScope {})
        `when`(propagator.inject(any(), any(), any<Propagator.Setter<Any>>())).thenAnswer { inv ->
            @Suppress("UNCHECKED_CAST")
            val setter = inv.getArgument<Propagator.Setter<Any>>(2)
            val carrier = inv.getArgument<Any>(1)
            setter.set(carrier, "traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-1111111111111111-01")
            Unit
        }

        val tracedReplay = DltReplayService(
            store = store,
            rawSender = RawJsonKafkaSender(kafkaTemplate),
            traceContextCodec = TraceContextCodec(tracer, propagator),
            meterRegistry = meterRegistry,
        )

        val headers = RecordHeaders().apply {
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC, "PlatformOrderReceived".toByteArray(StandardCharsets.UTF_8)))
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_PARTITION, intBytes(0)))
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_OFFSET, longBytes(100L)))
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_CONSUMER_GROUP, "waves-order".toByteArray(StandardCharsets.UTF_8)))
            add(RecordHeader(KafkaHeaders.DLT_EXCEPTION_MESSAGE, "sku missing".toByteArray(StandardCharsets.UTF_8)))
            add(RecordHeader(OutboxRelay.TYPE_ID_HEADER, "cc.miaooo.waves.common.event.PlatformOrderReceived".toByteArray(StandardCharsets.UTF_8)))
            add(RecordHeader(OutboxRelay.EVENT_ID_HEADER, "evt-order-1".toByteArray(StandardCharsets.UTF_8)))
            add(RecordHeader(TraceContextCodec.TRACEPARENT_HEADER, "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01".toByteArray(StandardCharsets.UTF_8)))
        }
        val orderListener = DltArchiveListener(store = store, serviceConsumerGroup = "waves-order")
        orderListener.onDltRecord(
            ConsumerRecord(
                "PlatformOrderReceived-dlt",
                0,
                1L,
                0L,
                org.apache.kafka.common.record.TimestampType.CREATE_TIME,
                0,
                0,
                "PORD-100",
                """{"eventId":"evt-order-1"}""".toByteArray(StandardCharsets.UTF_8),
                headers,
                java.util.Optional.empty(),
            ),
        )
        // 第二条用于测试 ignore + batch
        val headers2 = RecordHeaders(headers.toArray()).apply {
            remove(KafkaHeaders.DLT_ORIGINAL_OFFSET)
            add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_OFFSET, longBytes(101L)))
        }
        orderListener.onDltRecord(
            ConsumerRecord(
                "PlatformOrderReceived-dlt",
                0,
                2L,
                0L,
                org.apache.kafka.common.record.TimestampType.CREATE_TIME,
                0,
                0,
                "PORD-101",
                """{"eventId":"evt-order-2"}""".toByteArray(StandardCharsets.UTF_8),
                headers2,
                java.util.Optional.empty(),
            ),
        )

        `when`(kafkaTemplate.send(anyProducerRecord())).thenReturn(CompletableFuture.completedFuture(null))

        val replayed = tracedReplay.replay(1L)
        assertThat(replayed.status).isEqualTo(DltStatus.REPLAYED)
        assertThat(replayed.replayCount).isEqualTo(1)
        assertThat(replayed.replayedAt).isNotNull()

        @Suppress("UNCHECKED_CAST")
        val captor = ArgumentCaptor.forClass(ProducerRecord::class.java) as ArgumentCaptor<ProducerRecord<String, String>>
        verify(kafkaTemplate).send(captor.capture())
        val sent = captor.value
        assertThat(sent.topic()).isEqualTo("PlatformOrderReceived")
        assertThat(sent.key()).isEqualTo("PORD-100")
        val headerNames = sent.headers().map { it.key() }
        assertThat(headerNames).noneMatch { it.startsWith("kafka_dlt-") }
        assertThat(sent.headers().lastHeader(OutboxRelay.TYPE_ID_HEADER)?.value()?.toString(StandardCharsets.UTF_8))
            .isEqualTo("cc.miaooo.waves.common.event.PlatformOrderReceived")
        assertThat(sent.headers().lastHeader(TraceContextCodec.TRACEPARENT_HEADER)?.value()?.toString(StandardCharsets.UTF_8))
            .startsWith("00-4bf92f3577b34da6a3ce929d0e0e4736-")
        assertThat(sent.headers().lastHeader(DltReplayService.REPLAYED_ID_HEADER)?.value()?.toString(StandardCharsets.UTF_8))
            .isEqualTo("1")
        assertThat(meterRegistry.counter("waves.event.dlt.replayed", "topic", "PlatformOrderReceived").count())
            .isEqualTo(1.0)

        // 忽略第 2 条后再批量重放：1 成功，2 被拒绝计入 failures
        val ignored = tracedReplay.ignore(2L, "dirty test data")
        assertThat(ignored.status).isEqualTo(DltStatus.IGNORED)
        assertThat(ignored.resolutionNote).isEqualTo("dirty test data")

        val ex = assertThrows(BusinessException::class.java) {
            tracedReplay.replay(2L)
        }
        assertThat(ex.code).isEqualTo(400)

        val batchResult = tracedReplay.replayBatch(listOf(1L, 2L, 999L))
        assertThat(batchResult.requested).isEqualTo(3)
        assertThat(batchResult.succeeded).isEqualTo(1)
        assertThat(batchResult.failed).isEqualTo(2)
        assertThat(batchResult.failures.map { it.id }).containsExactlyInAnyOrder(2L, 999L)
        assertThat(store.countOpenByOriginalTopic("PlatformOrderReceived")).isEqualTo(0L)
    }

    @Test
    fun `DltArchiveAutoConfiguration backs off when disabled and wires store, replay, and open gauge when enabled`() {
        val baseRunner = ApplicationContextRunner()
            .withConfiguration(
                AutoConfigurations.of(
                    DataSourceAutoConfiguration::class.java,
                    JdbcTemplateAutoConfiguration::class.java,
                    EventingFlywayAutoConfiguration::class.java,
                    EventingInfrastructureAutoConfiguration::class.java,
                    DltArchiveAutoConfiguration::class.java,
                ),
            )

        baseRunner.run { context ->
            assertThat(context).doesNotHaveBean(DltArchiveStore::class.java)
            assertThat(context).doesNotHaveBean(DltReplayService::class.java)
        }

        val dbName = "dlt_auto_${UUID.randomUUID()}"
        val producerFactory = DefaultKafkaProducerFactory<Any, Any>(
            mapOf(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to "localhost:9092",
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG to StringSerializer::class.java,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG to StringSerializer::class.java,
            ),
        )
        val consumerFactory = DefaultKafkaConsumerFactory<Any, Any>(
            mapOf(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to "localhost:9092",
                ConsumerConfig.GROUP_ID_CONFIG to "waves-order",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
            ),
        )
        val registry = SimpleMeterRegistry()

        baseRunner
            .withBean(ProducerFactory::class.java, Supplier { producerFactory })
            .withBean(ConsumerFactory::class.java, Supplier { consumerFactory })
            .withBean(SimpleMeterRegistry::class.java, Supplier { registry })
            .withPropertyValues(
                "spring.datasource.url=jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.kafka.consumer.group-id=waves-order",
                "waves.eventing.dlt.archive.enabled=true",
                "waves.eventing.dlt.archive.topics[0]=PlatformOrderReceived-dlt",
            )
            .run { context ->
                assertThat(context).hasSingleBean(DltArchiveStore::class.java)
                assertThat(context).hasSingleBean(DltReplayService::class.java)
                assertThat(context).hasSingleBean(DltArchiveListener::class.java)
                assertThat(context).hasSingleBean(DltArchiveListenerLifecycle::class.java)
                val gauge = registry.find("waves.event.dlt.open.count").tag("topic", "PlatformOrderReceived").gauge()
                assertThat(gauge).isNotNull()
                assertThat(gauge!!.value()).isEqualTo(0.0)
                // 不启动容器连接 broker，验证 lifecycle 自动装配就绪即可
                producerFactory.destroy()
            }
    }

    @Test
    fun `archives records from allowedConsumerGroups whitelist and skips unrelated groups`() {
        val multiGroupListener = DltArchiveListener(
            store = store,
            serviceConsumerGroup = "waves-supply-chain",
            allowedConsumerGroups = setOf("waves-inventory", "waves-transfer", "waves-settlement"),
        )

        fun recordFor(group: String, topic: String, offset: Long) = ConsumerRecord(
            "$topic-dlt",
            0,
            offset,
            0L,
            org.apache.kafka.common.record.TimestampType.CREATE_TIME,
            0,
            0,
            "KEY-$offset",
            """{"eventId":"evt-$group-$offset"}""".toByteArray(StandardCharsets.UTF_8),
            RecordHeaders().apply {
                add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC, topic.toByteArray(StandardCharsets.UTF_8)))
                add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_PARTITION, intBytes(0)))
                add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_OFFSET, longBytes(offset)))
                add(RecordHeader(KafkaHeaders.DLT_ORIGINAL_CONSUMER_GROUP, group.toByteArray(StandardCharsets.UTF_8)))
            },
            java.util.Optional.empty(),
        )

        multiGroupListener.onDltRecord(recordFor("waves-inventory", "ShipmentCompleted", 1L))
        multiGroupListener.onDltRecord(recordFor("waves-transfer", "ShipmentCompleted", 2L))
        multiGroupListener.onDltRecord(recordFor("waves-settlement", "PurchaseInboundSettlementRequested", 3L))
        multiGroupListener.onDltRecord(recordFor("waves-order", "ShipmentCompleted", 4L))

        val page = store.list(DltStatus.OPEN, null, 0, 20)
        assertThat(page.total).isEqualTo(3L)
        assertThat(page.content.map { it.consumerGroup })
            .containsExactlyInAnyOrder("waves-inventory", "waves-transfer", "waves-settlement")
    }

    @Test
    fun `findDistinctTopics returns empty list when empty and sorted deduplicated original topics`() {
        assertThat(store.findDistinctTopics()).isEmpty()

        fun insertEvent(topic: String, offset: Long) {
            store.insertIgnoreDuplicate(
                NewDeadLetterEvent(
                    originalTopic = topic,
                    originalPartition = 0,
                    originalOffset = offset,
                    dltTopic = "$topic-dlt",
                    consumerGroup = "waves-inventory",
                    eventId = "evt-$offset",
                    eventKey = "K-$offset",
                    eventType = "type-$topic",
                    payloadJson = "{}",
                    traceparent = null,
                    exceptionClass = null,
                    exceptionMessage = null,
                    stacktrace = null,
                ),
            )
        }

        insertEvent("TopicZ", 1L)
        insertEvent("TopicA", 2L)
        insertEvent("TopicZ", 3L)

        assertThat(store.findDistinctTopics()).containsExactly("TopicA", "TopicZ")
    }
}
