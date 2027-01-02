package cc.miaooo.waves.eventing.outbox

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.SalesOrderReceivableRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.eventing.flyway.OutboxSchemaMigrator
import cc.miaooo.waves.eventing.kafka.RawJsonKafkaSender
import cc.miaooo.waves.eventing.tracing.TraceContextCodec
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.tracing.CurrentTraceContext
import io.micrometer.tracing.Span
import io.micrometer.tracing.TraceContext
import io.micrometer.tracing.Tracer
import io.micrometer.tracing.propagation.Propagator
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.header.internals.RecordHeaders
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.support.JacksonUtils
import org.springframework.kafka.support.serializer.JsonDeserializer
import org.springframework.transaction.support.TransactionTemplate
import java.math.BigDecimal
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.CompletableFuture

class OutboxEndToEndUnitTest {

    private lateinit var jdbcTemplate: JdbcTemplate
    private lateinit var txManager: DataSourceTransactionManager
    private lateinit var txTemplate: TransactionTemplate
    private lateinit var outboxStore: JdbcOutboxStore
    private lateinit var kafkaTemplate: KafkaTemplate<String, String>
    private lateinit var meterRegistry: SimpleMeterRegistry
    private lateinit var relay: OutboxRelay
    private lateinit var publisher: OutboxEventPublisher

    @Suppress("UNCHECKED_CAST")
    @BeforeEach
    fun setUp() {
        val dbName = "outbox_e2e_${UUID.randomUUID()}"
        val ds = DriverManagerDataSource(
            "jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "sa",
            "",
        )
        OutboxSchemaMigrator(ds).migrate()
        jdbcTemplate = JdbcTemplate(ds)
        txManager = DataSourceTransactionManager(ds)
        txTemplate = TransactionTemplate(txManager)
        outboxStore = JdbcOutboxStore(jdbcTemplate)
        kafkaTemplate = mock(KafkaTemplate::class.java) as KafkaTemplate<String, String>
        meterRegistry = SimpleMeterRegistry()
        val props = OutboxProperties().apply {
            enabled = true
            batchSize = 10
            maxRetries = 3
            retentionDays = 7
        }
        relay = OutboxRelay(
            outboxStore = outboxStore,
            rawSender = RawJsonKafkaSender(kafkaTemplate),
            transactionManager = txManager,
            traceContextCodec = TraceContextCodec(),
            properties = props,
            meterRegistry = meterRegistry,
        )
        publisher = OutboxEventPublisher(
            outboxStore = outboxStore,
            objectMapper = JacksonUtils.enhancedObjectMapper(),
            traceContextCodec = TraceContextCodec(),
            relay = null,
            meterRegistry = meterRegistry,
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun anyProducerRecord(): ProducerRecord<String, String> =
        any(ProducerRecord::class.java) as? ProducerRecord<String, String>
            ?: ProducerRecord("p", "k", "v")

    private fun sampleEvent(orderCode: String): SalesOrderReceivableRequested =
        SalesOrderReceivableRequested(
            aggregateId = orderCode,
            payload = SettlementItemPayload(
                itemCode = "SI-$orderCode",
                direction = SettlementDirection.RECEIVABLE,
                counterpartyType = CounterpartyType.CUSTOMER,
                counterpartyCode = "CUST-1",
                sourceType = SettlementSourceType.SALES_ORDER,
                sourceCode = orderCode,
                amount = BigDecimal("199.50"),
                remark = "test-$orderCode",
            ),
        )

    @Test
    fun `business transaction rollback leaves zero rows in outbox_event`() {
        runCatching {
            txTemplate.execute {
                publisher.publish(sampleEvent("SO-ROLLBACK"))
                error("simulate DB failure after publish")
            }
        }

        assertThat(outboxStore.countByStatus(OutboxStatus.PENDING)).isEqualTo(0L)
        assertThat(outboxStore.countByStatus(OutboxStatus.SENT)).isEqualTo(0L)
    }

    @Test
    fun `committed event dispatches raw JSON compatible with Spring Kafka JsonDeserializer`() {
        val tracer = mock(Tracer::class.java)
        val currentTraceContext = mock(CurrentTraceContext::class.java)
        val traceContext = mock(TraceContext::class.java)
        val propagator = mock(Propagator::class.java)
        val childSpan = mock(Span::class.java)
        val childCtx = mock(TraceContext::class.java)
        val spanBuilder = mock(Span.Builder::class.java)

        `when`(tracer.currentTraceContext()).thenReturn(currentTraceContext)
        `when`(currentTraceContext.context()).thenReturn(traceContext)
        `when`(propagator.inject(any(), any(), any<Propagator.Setter<Any>>())).thenAnswer { inv ->
            @Suppress("UNCHECKED_CAST")
            val setter = inv.getArgument<Propagator.Setter<Any>>(2)
            val carrier = inv.getArgument<Any>(1)
            setter.set(carrier, "traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01")
            Unit
        }
        `when`(propagator.extract(any(), any<Propagator.Getter<Any>>())).thenReturn(spanBuilder)
        `when`(spanBuilder.name(any<String>() ?: "op")).thenReturn(spanBuilder)
        `when`(spanBuilder.start()).thenReturn(childSpan)
        `when`(childSpan.context()).thenReturn(childCtx)
        `when`(tracer.withSpan(childSpan)).thenReturn(Tracer.SpanInScope {})

        val codec = TraceContextCodec(tracer, propagator)
        val tracedPublisher = OutboxEventPublisher(
            outboxStore = outboxStore,
            objectMapper = JacksonUtils.enhancedObjectMapper(),
            traceContextCodec = codec,
            relay = null,
            meterRegistry = meterRegistry,
        )
        val tracedRelay = OutboxRelay(
            outboxStore = outboxStore,
            rawSender = RawJsonKafkaSender(kafkaTemplate),
            transactionManager = txManager,
            traceContextCodec = codec,
            properties = OutboxProperties().apply { enabled = true },
            meterRegistry = meterRegistry,
        )

        val event = sampleEvent("SO-100")
        txTemplate.execute {
            tracedPublisher.publish(event)
        }

        assertThat(outboxStore.countByStatus(OutboxStatus.PENDING)).isEqualTo(1L)

        `when`(kafkaTemplate.send(anyProducerRecord())).thenReturn(CompletableFuture.completedFuture(null))

        tracedRelay.dispatchNextBatch()

        @Suppress("UNCHECKED_CAST")
        val captor = ArgumentCaptor.forClass(ProducerRecord::class.java) as ArgumentCaptor<ProducerRecord<String, String>>
        verify(kafkaTemplate).send(captor.capture())
        val sent = captor.value
        assertThat(sent.topic()).isEqualTo("SalesOrderReceivableRequested")
        assertThat(sent.key()).isEqualTo("SO-100")
        assertThat(sent.headers().lastHeader(OutboxRelay.TYPE_ID_HEADER)?.value()?.toString(StandardCharsets.UTF_8))
            .isEqualTo(SalesOrderReceivableRequested::class.java.name)
        assertThat(sent.headers().lastHeader(TraceContextCodec.TRACEPARENT_HEADER)?.value()?.toString(StandardCharsets.UTF_8))
            .startsWith("00-4bf92f3577b34da6a3ce929d0e0e4736-")

        // 验证消费侧 JsonDeserializer 可直接原样反序列化，无二次 JSON 转义问题
        val deserializer = JsonDeserializer<Any>().apply {
            configure(mapOf(JsonDeserializer.TRUSTED_PACKAGES to "cc.miaooo.waves.common.*"), false)
        }
        val headers = RecordHeaders(sent.headers().toArray())
        val deserialized = deserializer.deserialize(sent.topic(), headers, sent.value().toByteArray(StandardCharsets.UTF_8))
        assertThat(deserialized).isInstanceOf(SalesOrderReceivableRequested::class.java)
        val recovered = deserialized as SalesOrderReceivableRequested
        assertThat(recovered.eventId).isEqualTo(event.eventId)
        assertThat(recovered.aggregateId).isEqualTo("SO-100")
        assertThat(recovered.payload.amount).isEqualByComparingTo("199.50")

        assertThat(outboxStore.countByStatus(OutboxStatus.PENDING)).isEqualTo(0L)
        assertThat(outboxStore.countByStatus(OutboxStatus.SENT)).isEqualTo(1L)
        assertThat(meterRegistry.counter("waves.outbox.dispatch", "topic", "SalesOrderReceivableRequested", "outcome", "success").count())
            .isEqualTo(1.0)
    }

    @Test
    fun `preserves FIFO ordering per event_key across batch failures and backoff`() {
        txTemplate.execute {
            publisher.publish(sampleEvent("SO-KEY-1")) // id = 1
            publisher.publish(sampleEvent("SO-KEY-1")) // id = 2 (同 key 必须等待 id=1)
            publisher.publish(sampleEvent("SO-KEY-2")) // id = 3 (不同 key 可正常发送)
        }

        val sentOrder = mutableListOf<String>()
        var failKey1 = true
        `when`(kafkaTemplate.send(anyProducerRecord())).thenAnswer { inv ->
            val rec = inv.getArgument<ProducerRecord<String, String>>(0)
            if (rec.key() == "SO-KEY-1" && failKey1) {
                CompletableFuture.failedFuture<Any>(RuntimeException("broker down for key-1"))
            } else {
                sentOrder += "${rec.key()}:${rec.headers().lastHeader(OutboxRelay.EVENT_ID_HEADER)!!.value().toString(StandardCharsets.UTF_8)}"
                CompletableFuture.completedFuture(null)
            }
        }

        // 第一轮：id=1 失败退避，同 key 的 id=2 被跳过，但 id=3 (SO-KEY-2) 成功
        relay.dispatchNextBatch()
        assertThat(sentOrder).hasSize(1)
        assertThat(sentOrder[0]).startsWith("SO-KEY-2:")
        assertThat(outboxStore.findById(1L)!!.status).isEqualTo(OutboxStatus.PENDING)
        assertThat(outboxStore.findById(1L)!!.retryCount).isEqualTo(1)
        assertThat(outboxStore.findById(2L)!!.status).isEqualTo(OutboxStatus.PENDING)
        assertThat(outboxStore.findById(3L)!!.status).isEqualTo(OutboxStatus.SENT)

        // id=1 处于退避窗口期间再次轮询：SQL FIFO 守卫保证 id=2 不会抢跑！
        relay.dispatchNextBatch()
        assertThat(sentOrder).hasSize(1)
        assertThat(outboxStore.findById(2L)!!.status).isEqualTo(OutboxStatus.PENDING)

        // 模拟退避到期并恢复 broker：id=1 先发出，随后 id=2 才发出
        jdbcTemplate.update("UPDATE outbox_event SET next_retry_at = ? WHERE id = 1", java.sql.Timestamp.from(Instant.now().minusSeconds(5)))
        failKey1 = false
        relay.dispatchNextBatch()
        relay.dispatchNextBatch()

        assertThat(sentOrder).hasSize(3)
        assertThat(sentOrder[1]).startsWith("SO-KEY-1:")
        assertThat(sentOrder[2]).startsWith("SO-KEY-1:")
        assertThat(outboxStore.countByStatus(OutboxStatus.SENT)).isEqualTo(3L)
    }

    @Test
    fun `marks DEAD after maxRetries and supports manual resetToPending and cleanupSent`() {
        txTemplate.execute {
            publisher.publish(sampleEvent("SO-DEAD"))
        }

        `when`(kafkaTemplate.send(anyProducerRecord()))
            .thenReturn(CompletableFuture.failedFuture(RuntimeException("persistent failure")))

        // maxRetries = 3：连续 3 次失败后置为 DEAD
        repeat(3) {
            jdbcTemplate.update(
                "UPDATE outbox_event SET next_retry_at = ? WHERE id = 1",
                java.sql.Timestamp.from(Instant.now().minusSeconds(5)),
            )
            relay.dispatchNextBatch()
        }

        val deadRecord = outboxStore.findById(1L)!!
        assertThat(deadRecord.status).isEqualTo(OutboxStatus.DEAD)
        assertThat(deadRecord.retryCount).isEqualTo(3)
        assertThat(outboxStore.countByStatus(OutboxStatus.DEAD)).isEqualTo(1L)

        // 人工重试重置为 PENDING
        assertThat(outboxStore.resetToPending(1L)).isTrue()
        `when`(kafkaTemplate.send(anyProducerRecord())).thenReturn(CompletableFuture.completedFuture(null))
        relay.dispatchNextBatch()
        assertThat(outboxStore.findById(1L)!!.status).isEqualTo(OutboxStatus.SENT)

        // 模拟 10 天前 SENT 记录被清理
        jdbcTemplate.update(
            "UPDATE outbox_event SET sent_at = ? WHERE id = 1",
            java.sql.Timestamp.from(Instant.now().minus(10, ChronoUnit.DAYS)),
        )
        assertThat(relay.cleanupSent()).isEqualTo(1)
        assertThat(outboxStore.findById(1L)).isNull()
    }

    @Test
    fun `findDistinctTopics returns empty list when empty and sorted deduplicated topics`() {
        assertThat(outboxStore.findDistinctTopics()).isEmpty()

        outboxStore.insert(
            NewOutboxEvent(
                eventId = "evt-t1",
                topic = "TopicB",
                eventKey = "K-1",
                eventType = "typeB",
                payloadJson = "{}",
                traceparent = null,
            ),
        )
        outboxStore.insert(
            NewOutboxEvent(
                eventId = "evt-t2",
                topic = "TopicA",
                eventKey = "K-2",
                eventType = "typeA",
                payloadJson = "{}",
                traceparent = null,
            ),
        )
        outboxStore.insert(
            NewOutboxEvent(
                eventId = "evt-t3",
                topic = "TopicB",
                eventKey = "K-3",
                eventType = "typeB",
                payloadJson = "{}",
                traceparent = null,
            ),
        )

        assertThat(outboxStore.findDistinctTopics()).containsExactly("TopicA", "TopicB")
    }
}
