package cc.miaooo.waves.task.service

import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import io.micrometer.tracing.Tracer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@SpringBootTest(
    properties = [
        "spring.autoconfigure.exclude=" +
            "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration," +
            "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration," +
            "org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration," +
            "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
        "waves.auth.permission-report.enabled=false",
    ],
)
class TaskAsyncConfigTest {

    @Autowired
    @Qualifier("taskExecutor")
    private lateinit var executor: ThreadPoolTaskExecutor

    @Autowired
    private lateinit var observationRegistry: ObservationRegistry

    @Autowired
    private lateinit var tracer: Tracer

    @Test
    fun `taskExecutor propagates traceId across async boundary`() {
        val parentTraceId = AtomicReference<String?>()
        val childTraceId = AtomicReference<String?>()
        val latch = CountDownLatch(1)

        Observation.createNotStarted("task-async-test", observationRegistry).observe {
            parentTraceId.set(tracer.currentSpan()?.context()?.traceId())
            executor.execute {
                try {
                    childTraceId.set(tracer.currentSpan()?.context()?.traceId())
                } finally {
                    latch.countDown()
                }
            }
        }

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue()
        assertThat(parentTraceId.get()).isNotBlank()
        assertThat(childTraceId.get()).isEqualTo(parentTraceId.get())
    }
}
