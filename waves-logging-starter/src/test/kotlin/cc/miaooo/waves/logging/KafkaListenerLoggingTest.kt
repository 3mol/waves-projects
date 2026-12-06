package cc.miaooo.waves.logging

import cc.miaooo.waves.logging.config.WavesLoggingProperties
import cc.miaooo.waves.logging.kafka.KafkaListenerLoggingBatchInterceptor
import cc.miaooo.waves.logging.kafka.KafkaListenerLoggingContainerFactoryPostProcessor
import cc.miaooo.waves.logging.kafka.KafkaListenerLoggingRecordInterceptor
import cc.miaooo.waves.logging.kafka.KafkaListenerTarget
import cc.miaooo.waves.logging.kafka.KafkaListenerTargetResolver
import cc.miaooo.waves.logging.support.LogPayloadFormatter
import cc.miaooo.waves.logging.support.TopicExclusionMatcher
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.apache.kafka.clients.consumer.Consumer
import org.apache.kafka.clients.consumer.ConsumerGroupMetadata
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.ConsumerRecords
import org.apache.kafka.common.TopicPartition
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.kafka.annotation.KafkaHandler
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory
import org.springframework.kafka.config.ContainerCustomizer
import org.springframework.kafka.core.ConsumerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.BatchInterceptor
import org.springframework.kafka.listener.CommonErrorHandler
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer
import org.springframework.kafka.listener.ContainerProperties
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.listener.DelegatingMessageListener
import org.springframework.kafka.listener.ListenerExecutionFailedException
import org.springframework.kafka.listener.MessageListener
import org.springframework.kafka.listener.RecordInterceptor
import org.springframework.kafka.listener.adapter.BatchMessagingMessageListenerAdapter
import org.springframework.kafka.listener.adapter.DelegatingInvocableHandler
import org.springframework.kafka.listener.adapter.HandlerAdapter
import org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter
import org.springframework.kafka.test.context.EmbeddedKafka
import org.springframework.messaging.handler.annotation.support.DefaultMessageHandlerMethodFactory
import org.springframework.util.backoff.FixedBackOff
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.function.Supplier

class KafkaListenerLoggingUnitTest {

    private lateinit var starterSubLoggers: List<Logger>
    private lateinit var starterAppender: ListAppender<ILoggingEvent>

    @BeforeEach
    fun setUp() {
        starterSubLoggers = listOf(
            "cc.miaooo.waves.logging.config",
            "cc.miaooo.waves.logging.http",
            "cc.miaooo.waves.logging.kafka",
            "cc.miaooo.waves.logging.support",
        ).map { LoggerFactory.getLogger(it) as Logger }
        starterAppender = ListAppender<ILoggingEvent>().apply { start() }
        starterSubLoggers.forEach { it.addAppender(starterAppender) }
    }

    @AfterEach
    fun tearDown() {
        starterSubLoggers.forEach { it.detachAppender(starterAppender) }
    }

    @Test
    fun `target resolver unwraps delegating listeners and adapter methods`() {
        val bean = SampleRecordConsumer()
        val method = SampleRecordConsumer::class.java.getDeclaredMethod("handleOrder", String::class.java)
        val adapter = RecordMessagingMessageListenerAdapter<String, String>(bean, method).apply {
            val invocable = DefaultMessageHandlerMethodFactory().createInvocableHandlerMethod(bean, method)
            setHandlerMethod(HandlerAdapter(invocable))
        }
        val wrapped = DelegatingMessageListener { adapter }

        val container = createContainer(wrapped)
        val resolved = KafkaListenerTargetResolver.resolve(container)!!
        assertThat(resolved.targetClass).isEqualTo(SampleRecordConsumer::class.java)
        assertThat(resolved.resolveHandlerName("anything")).isEqualTo("SampleRecordConsumer#handleOrder")
        assertThat(KafkaListenerTargetResolver.isBatchListener(container)).isFalse()

        val directListener = MessageListener<String, String> { }
        val directContainer = createContainer(directListener)
        val directResolved = KafkaListenerTargetResolver.resolve(directContainer)!!
        assertThat(directResolved.targetClass).isEqualTo(directListener::class.java)
        assertThat(directResolved.resolveHandlerName(null)).endsWith("#onMessage")

        val batchMethod = SampleBatchConsumer::class.java.getDeclaredMethod("handleBatch", List::class.java)
        val batchBean = SampleBatchConsumer()
        val batchAdapter = BatchMessagingMessageListenerAdapter<String, String>(batchBean, batchMethod)
        assertThat(KafkaListenerTargetResolver.isBatchListener(createContainer(batchAdapter))).isTrue()

        val multiHandler = SampleMultiHandlerConsumer()
        val m1 = SampleMultiHandlerConsumer::class.java.getDeclaredMethod("onString", String::class.java)
        val factory = DefaultMessageHandlerMethodFactory()
        val delegatingHandler = DelegatingInvocableHandler(
            listOf(factory.createInvocableHandlerMethod(multiHandler, m1)),
            null,
            multiHandler,
            null,
            null,
            null,
            null,
        )
        val multiAdapter = RecordMessagingMessageListenerAdapter<String, Any>(multiHandler, m1).apply {
            setHandlerMethod(HandlerAdapter(delegatingHandler))
        }
        val multiResolved = KafkaListenerTargetResolver.resolve(createContainer(multiAdapter))!!
        assertThat(multiResolved.resolveHandlerName("hello")).isEqualTo("SampleMultiHandlerConsumer#onString")
        assertThat(multiResolved.resolveHandlerName(123)).isEqualTo("SampleMultiHandlerConsumer")
        assertThat(multiResolved.resolveHandlerName(null)).isEqualTo("SampleMultiHandlerConsumer")
    }

    @Test
    fun `record interceptor logs target class on success failure missing intercept and skips excluded topics`() {
        val logger = LoggerFactory.getLogger(SampleRecordConsumer::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)

        try {
            val nanoClock = AtomicLong(1_000_000L)
            val fixedClock = Clock.fixed(Instant.parse("2026-12-06T15:00:00Z"), ZoneId.of("Asia/Shanghai"))
            val props = WavesLoggingProperties()
            val formatter = LogPayloadFormatter(LogPayloadFormatter.fallbackObjectMapper(), props)
            val interceptor = KafkaListenerLoggingRecordInterceptor(
                target = KafkaListenerTarget(SampleRecordConsumer::class.java, "handleOrder", null),
                containerGroupId = "waves-order",
                properties = props,
                topicMatcher = TopicExclusionMatcher(listOf("*-dlt")),
                formatter = formatter,
                clock = fixedClock,
                nanoTimeSupplier = { nanoClock.get() },
            )
            val consumer = mockConsumer("waves-order")

            val record = ConsumerRecord<Any, Any>("PlatformOrderReceived", 0, 42L, "SO-1", """{"token":"abc","code":"SO-1"}""")
            interceptor.intercept(record, consumer)
            nanoClock.addAndGet(25_000_000L)
            interceptor.success(record, consumer)
            interceptor.afterRecord(record, consumer)

            assertThat(appender.list).hasSize(1)
            val okEvent = appender.list.single()
            assertThat(okEvent.level).isEqualTo(Level.INFO)
            assertThat(okEvent.formattedMessage)
                .contains("topic=PlatformOrderReceived")
                .contains("partition=0")
                .contains("offset=42")
                .contains("group=waves-order")
                .contains("key=SO-1")
                .contains("handler=SampleRecordConsumer#handleOrder")
                .contains("requestTime=2026-12-06T23:00:00+08:00")
                .contains("durationMs=25")
                .contains("outcome=OK")
                .contains(""""token":"***"""")
                .doesNotContain("abc")

            appender.list.clear()

            // Failure without prior intercept (e.g. DeserializationException)
            val failRecord = ConsumerRecord<Any, Any>("PlatformOrderReceived", 1, 7L, null, "bad-payload")
            val wrappedEx = ListenerExecutionFailedException("failed", IllegalArgumentException("bad input"))
            interceptor.failure(failRecord, wrappedEx, consumer)
            interceptor.clearThreadState(consumer)

            assertThat(appender.list).hasSize(1)
            val failEvent = appender.list.single()
            assertThat(failEvent.level).isEqualTo(Level.ERROR)
            assertThat(failEvent.formattedMessage)
                .contains("outcome=ERROR")
                .contains("exception=IllegalArgumentException")
                .contains("errorMsg=bad input")
                .contains("durationMs=0")

            appender.list.clear()

            // Excluded topic
            val dltRecord = ConsumerRecord<Any, Any>("PlatformOrderReceived-dlt", 0, 1L, "SO-1", "dead")
            interceptor.intercept(dltRecord, consumer)
            interceptor.success(dltRecord, consumer)
            assertThat(appender.list).isEmpty()
            assertThat(starterAppender.list).isEmpty()
        } finally {
            logger.detachAppender(appender)
        }
    }

    @Test
    fun `batch interceptor logs target class on success failure and skips excluded topics`() {
        val logger = LoggerFactory.getLogger(SampleBatchConsumer::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)

        try {
            val nanoClock = AtomicLong(10_000_000L)
            val fixedClock = Clock.fixed(Instant.parse("2026-12-06T15:00:00Z"), ZoneId.of("Asia/Shanghai"))
            val props = WavesLoggingProperties()
            val formatter = LogPayloadFormatter(LogPayloadFormatter.fallbackObjectMapper(), props)
            val interceptor = KafkaListenerLoggingBatchInterceptor(
                target = KafkaListenerTarget(SampleBatchConsumer::class.java, "handleBatch", null),
                containerGroupId = "waves-batch",
                properties = props,
                topicMatcher = TopicExclusionMatcher(listOf("*-dlt")),
                formatter = formatter,
                clock = fixedClock,
                nanoTimeSupplier = { nanoClock.get() },
            )
            val consumer = mockConsumer("waves-batch")

            val tp = TopicPartition("BatchTopic", 0)
            val records = ConsumerRecords(
                mapOf(
                    tp to listOf(
                        ConsumerRecord<Any, Any>("BatchTopic", 0, 1L, "k1", """{"password":"p1","id":1}"""),
                        ConsumerRecord<Any, Any>("BatchTopic", 0, 2L, "k2", """{"id":2}"""),
                    ),
                ),
            )
            interceptor.intercept(records, consumer)
            nanoClock.addAndGet(15_000_000L)
            interceptor.success(records, consumer)

            assertThat(appender.list).hasSize(1)
            assertThat(appender.list.single().level).isEqualTo(Level.INFO)
            assertThat(appender.list.single().formattedMessage)
                .contains("topics=BatchTopic")
                .contains("count=2")
                .contains("durationMs=15")
                .contains("outcome=OK")
                .contains(""""password":"***"""")
                .doesNotContain("p1")

            appender.list.clear()
            interceptor.failure(records, ListenerExecutionFailedException("boom", RuntimeException("batch err")), consumer)
            assertThat(appender.list).hasSize(1)
            assertThat(appender.list.single().level).isEqualTo(Level.ERROR)
            assertThat(appender.list.single().formattedMessage)
                .contains("outcome=ERROR")
                .contains("exception=RuntimeException")
                .contains("errorMsg=batch err")

            appender.list.clear()
            val dltRecords = ConsumerRecords(
                mapOf(TopicPartition("BatchTopic-dlt", 0) to listOf(ConsumerRecord<Any, Any>("BatchTopic-dlt", 0, 1L, "k", "x"))),
            )
            interceptor.intercept(dltRecords, consumer)
            interceptor.success(dltRecords, consumer)
            interceptor.clearThreadState(consumer)
            assertThat(appender.list).isEmpty()
            assertThat(starterAppender.list).isEmpty()
        } finally {
            logger.detachAppender(appender)
        }
    }

    @Test
    fun `post processor preserves existing container customizer and existing record and batch interceptors`() {
        val props = WavesLoggingProperties()
        val postProcessor = KafkaListenerLoggingContainerFactoryPostProcessor(
            propertiesProvider = fixedProvider(props),
            objectMapperProvider = fixedProvider(LogPayloadFormatter.fallbackObjectMapper()),
            clockProvider = fixedProvider(Clock.systemDefaultZone()),
        )

        val factory = ConcurrentKafkaListenerContainerFactory<String, String>()
        val existingCustomizerCalled = AtomicBoolean(false)
        val existingRecordInterceptorCalled = AtomicBoolean(false)

        factory.setContainerCustomizer(
            ContainerCustomizer { container ->
                existingCustomizerCalled.set(true)
                container.setRecordInterceptor(
                    object : RecordInterceptor<String, String> {
                        override fun intercept(
                            record: ConsumerRecord<String, String>,
                            consumer: Consumer<String, String>,
                        ): ConsumerRecord<String, String> {
                            existingRecordInterceptorCalled.set(true)
                            return record
                        }
                    },
                )
            },
        )

        postProcessor.postProcessAfterInitialization(factory, "kafkaListenerContainerFactory")
        // Second pass must be idempotent
        postProcessor.postProcessAfterInitialization(factory, "kafkaListenerContainerFactory")

        @Suppress("UNCHECKED_CAST")
        val customizer = KafkaListenerTargetResolver.readField(
            factory.javaClass.superclass,
            factory,
            "containerCustomizer",
        ) as ContainerCustomizer<String, String, ConcurrentMessageListenerContainer<String, String>>

        val bean = SampleRecordConsumer()
        val method = SampleRecordConsumer::class.java.getDeclaredMethod("handleOrder", String::class.java)
        val adapter = RecordMessagingMessageListenerAdapter<String, String>(bean, method)
        val container = createContainer(adapter)
        @Suppress("UNCHECKED_CAST")
        customizer.configure(container as ConcurrentMessageListenerContainer<String, String>)
        // Repeat configuration on same container must not double-wrap
        customizer.configure(container)

        assertThat(existingCustomizerCalled).isTrue()
        @Suppress("UNCHECKED_CAST")
        val recordInterceptor = KafkaListenerTargetResolver.readField(
            container.javaClass.superclass,
            container,
            "recordInterceptor",
        ) as RecordInterceptor<String, String>
        @Suppress("UNCHECKED_CAST")
        recordInterceptor.intercept(ConsumerRecord("t", 0, 0L, "k", "v"), mockConsumer("g") as Consumer<String, String>)
        assertThat(existingRecordInterceptorCalled).isTrue()

        // Also test BatchInterceptor composition
        val existingBatchCalled = AtomicBoolean(false)
        val batchBean = SampleBatchConsumer()
        val batchMethod = SampleBatchConsumer::class.java.getDeclaredMethod("handleBatch", List::class.java)
        val batchAdapter = BatchMessagingMessageListenerAdapter<String, String>(batchBean, batchMethod)
        val batchContainer = createContainer(batchAdapter)
        @Suppress("UNCHECKED_CAST")
        (batchContainer as ConcurrentMessageListenerContainer<Any, Any>).setBatchInterceptor(
            object : BatchInterceptor<Any, Any> {
                override fun intercept(
                    records: ConsumerRecords<Any, Any>,
                    consumer: Consumer<Any, Any>,
                ): ConsumerRecords<Any, Any> {
                    existingBatchCalled.set(true)
                    return records
                }
            },
        )
        postProcessor.customizeContainer(batchContainer)
        @Suppress("UNCHECKED_CAST")
        val composedBatch = KafkaListenerTargetResolver.readField(
            batchContainer.javaClass.superclass,
            batchContainer,
            "batchInterceptor",
        ) as BatchInterceptor<Any, Any>
        composedBatch.intercept(ConsumerRecords.empty(), mockConsumer("g"))
        assertThat(existingBatchCalled).isTrue()
    }

    @Suppress("UNCHECKED_CAST")
    private fun createContainer(listener: Any): ConcurrentMessageListenerContainer<String, String> {
        val cf = mock(ConsumerFactory::class.java) as ConsumerFactory<String, String>
        val props = ContainerProperties("test-topic").apply {
            groupId = "test-group"
            messageListener = listener
        }
        return ConcurrentMessageListenerContainer(cf, props)
    }

    @Suppress("UNCHECKED_CAST")
    private fun mockConsumer(groupId: String): Consumer<Any, Any> {
        val consumer = mock(Consumer::class.java) as Consumer<Any, Any>
        `when`(consumer.groupMetadata()).thenReturn(ConsumerGroupMetadata(groupId))
        return consumer
    }

    private fun <T : Any> fixedProvider(value: T?): ObjectProvider<T> = object : ObjectProvider<T> {
        override fun getObject(): T = value ?: throw IllegalStateException("missing")
        override fun getObject(vararg args: Any): T = getObject()
        override fun getIfAvailable(): T? = value
        override fun getIfAvailable(defaultSupplier: Supplier<T>): T = value ?: defaultSupplier.get()
        override fun getIfUnique(): T? = value
    }

    class SampleRecordConsumer {
        fun handleOrder(payload: String) {}
    }

    class SampleBatchConsumer {
        fun handleBatch(records: List<ConsumerRecord<String, String>>) {}
    }

    class SampleMultiHandlerConsumer {
        @KafkaHandler
        fun onString(msg: String) {}
    }
}

@SpringBootTest(
    classes = [KafkaListenerEmbeddedIntegrationTest.TestApp::class],
    properties = [
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "spring.kafka.producer.key-serializer=org.apache.kafka.common.serialization.StringSerializer",
        "spring.kafka.producer.value-serializer=org.apache.kafka.common.serialization.StringSerializer",
        "waves.logging.kafka.exclude-topics=*-dlt",
    ],
)
@EmbeddedKafka(
    partitions = 1,
    topics = [
        "logging-demo-ok",
        "logging-demo-fail",
        "logging-demo-dlt",
        "logging-demo-batch",
    ],
    bootstrapServersProperty = "spring.kafka.bootstrap-servers",
)
class KafkaListenerEmbeddedIntegrationTest {

    @Autowired
    private lateinit var kafkaTemplate: KafkaTemplate<String, String>

    @Autowired
    private lateinit var testConsumer: DemoKafkaListeners

    private lateinit var listenerLogger: Logger
    private lateinit var batchListenerLogger: Logger
    private lateinit var starterSubLoggers: List<Logger>
    private lateinit var listenerAppender: ListAppender<ILoggingEvent>
    private lateinit var batchAppender: ListAppender<ILoggingEvent>
    private lateinit var starterAppender: ListAppender<ILoggingEvent>

    @BeforeEach
    fun setUp() {
        listenerLogger = LoggerFactory.getLogger(DemoKafkaListeners::class.java) as Logger
        batchListenerLogger = LoggerFactory.getLogger(DemoBatchKafkaListener::class.java) as Logger
        starterSubLoggers = listOf(
            "cc.miaooo.waves.logging.config",
            "cc.miaooo.waves.logging.http",
            "cc.miaooo.waves.logging.kafka",
            "cc.miaooo.waves.logging.support",
        ).map { LoggerFactory.getLogger(it) as Logger }

        listenerAppender = ListAppender<ILoggingEvent>().apply { start() }
        batchAppender = ListAppender<ILoggingEvent>().apply { start() }
        starterAppender = ListAppender<ILoggingEvent>().apply { start() }

        listenerLogger.addAppender(listenerAppender)
        batchListenerLogger.addAppender(batchAppender)
        starterSubLoggers.forEach { it.addAppender(starterAppender) }
    }

    @AfterEach
    fun tearDown() {
        listenerLogger.detachAppender(listenerAppender)
        batchListenerLogger.detachAppender(batchAppender)
        starterSubLoggers.forEach { it.detachAppender(starterAppender) }
    }

    @Test
    fun `logs on target kafka listener classes for success failure batch and skips excluded topic`() {
        kafkaTemplate.send("logging-demo-ok", "KEY-1", """{"orderCode":"SO-1","password":"secret"}""").get()
        kafkaTemplate.send("logging-demo-fail", "KEY-2", """{"orderCode":"SO-2","token":"tok-2"}""").get()
        kafkaTemplate.send("logging-demo-dlt", "KEY-3", """{"dead":"true"}""").get()
        kafkaTemplate.send("logging-demo-batch", "KEY-4", """{"batch":1,"secret":"s1"}""").get()

        await().atMost(Duration.ofSeconds(15)).untilAsserted {
            assertThat(testConsumer.okReceived).isNotEmpty
            assertThat(testConsumer.failInvocations.get()).isGreaterThanOrEqualTo(1)
            assertThat(testConsumer.dltReceived).isNotEmpty
            assertThat(batchAppender.list).isNotEmpty
            assertThat(listenerAppender.list.size).isGreaterThanOrEqualTo(2)
        }

        assertThat(starterAppender.list).isEmpty()

        val okLog = listenerAppender.list.first { it.formattedMessage.contains("topic=logging-demo-ok") }
        assertThat(okLog.loggerName).isEqualTo(DemoKafkaListeners::class.java.name)
        assertThat(okLog.level).isEqualTo(Level.INFO)
        assertThat(okLog.formattedMessage)
            .contains("handler=DemoKafkaListeners#onOk")
            .contains("key=KEY-1")
            .contains("group=logging-test-group")
            .contains("durationMs=")
            .contains("requestTime=")
            .contains("outcome=OK")
            .contains(""""password":"***"""")
            .doesNotContain("secret")

        val failLog = listenerAppender.list.first { it.formattedMessage.contains("topic=logging-demo-fail") }
        assertThat(failLog.loggerName).isEqualTo(DemoKafkaListeners::class.java.name)
        assertThat(failLog.level).isEqualTo(Level.ERROR)
        assertThat(failLog.formattedMessage)
            .contains("handler=DemoKafkaListeners#onFail")
            .contains("outcome=ERROR")
            .contains("exception=IllegalStateException")
            .contains("errorMsg=simulated consumer boom")
            .contains("durationMs=")
            .contains(""""token":"***"""")
            .doesNotContain("tok-2")

        assertThat(listenerAppender.list.none { it.formattedMessage.contains("logging-demo-dlt") }).isTrue()

        val batchLog = batchAppender.list.first()
        assertThat(batchLog.loggerName).isEqualTo(DemoBatchKafkaListener::class.java.name)
        assertThat(batchLog.level).isEqualTo(Level.INFO)
        assertThat(batchLog.formattedMessage)
            .contains("topics=logging-demo-batch")
            .contains("handler=DemoBatchKafkaListener#onBatch")
            .contains("outcome=OK")
            .contains(""""secret":"***"""")
            .doesNotContain("s1")
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(DemoKafkaListeners::class, DemoBatchKafkaListener::class)
    class TestApp {
        @Bean
        fun noRetryErrorHandler(): CommonErrorHandler = DefaultErrorHandler(FixedBackOff(0L, 0L))
    }

    class DemoKafkaListeners {
        val okReceived = CopyOnWriteArrayList<String>()
        val dltReceived = CopyOnWriteArrayList<String>()
        val failInvocations = AtomicInteger(0)

        @KafkaListener(topics = ["logging-demo-ok"], groupId = "logging-test-group")
        fun onOk(payload: String) {
            okReceived.add(payload)
        }

        @KafkaListener(topics = ["logging-demo-fail"], groupId = "logging-test-group")
        fun onFail(payload: String) {
            failInvocations.incrementAndGet()
            throw IllegalStateException("simulated consumer boom")
        }

        @KafkaListener(topics = ["logging-demo-dlt"], groupId = "logging-test-group")
        fun onDlt(payload: String) {
            dltReceived.add(payload)
        }
    }

    class DemoBatchKafkaListener {
        @KafkaListener(
            topics = ["logging-demo-batch"],
            groupId = "logging-batch-test-group",
            batch = "true",
        )
        fun onBatch(records: List<ConsumerRecord<String, String>>) {
            // batch consumed
        }
    }
}
