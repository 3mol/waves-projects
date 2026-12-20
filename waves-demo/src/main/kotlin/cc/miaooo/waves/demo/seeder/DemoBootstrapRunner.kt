package cc.miaooo.waves.demo.seeder

import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.engine.RoleEngine
import cc.miaooo.waves.demo.logging.DemoEventLogger
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import java.util.concurrent.Executors

/**
 * 启动后在后台线程幂等执行 Seeder，避免阻塞 Spring 启动与健康检查。
 */
@Component
class DemoBootstrapRunner(
    private val props: DemoProperties,
    private val seeder: DemoSeeder,
    private val roleEngine: RoleEngine,
    private val eventLogger: DemoEventLogger,
) {
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "waves-demo-bootstrap").apply { isDaemon = true }
    }

    @EventListener(ApplicationReadyEvent::class)
    fun onReady() {
        if (!props.autoSeed && !props.autoStart) return
        executor.submit {
            var attempt = 0
            while (props.autoSeed && attempt < 15) {
                attempt++
                try {
                    seeder.seed(roleEngine.runId)
                    break
                } catch (ex: Exception) {
                    eventLogger.control(
                        "seeder attempt $attempt failed, retrying in 5s: ${ex.message}",
                        mapOf("runId" to roleEngine.runId),
                    )
                    runCatching { Thread.sleep(5_000L) }
                }
            }
            if (props.autoStart) {
                roleEngine.start()
            }
        }
    }
}
