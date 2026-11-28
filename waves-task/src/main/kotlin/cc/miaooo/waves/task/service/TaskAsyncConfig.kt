package cc.miaooo.waves.task.service

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.task.support.ContextPropagatingTaskDecorator
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import java.util.concurrent.ThreadPoolExecutor

/**
 * 任务执行线程池。
 *
 * 限制 maxPoolSize=8 防止单实例并发跑太多 xlsx 解析（POI 内存大）。
 * 任务积压时由 CallerRunsPolicy 让调用线程兜底执行（轻量背压）。
 */
@Configuration
@EnableAsync
class TaskAsyncConfig(
    @Value("\${waves.task.executor.core:4}") private val core: Int,
    @Value("\${waves.task.executor.max:8}") private val max: Int,
    @Value("\${waves.task.executor.queue:32}") private val queue: Int,
) {

    @Bean("taskExecutor")
    fun taskExecutor(): ThreadPoolTaskExecutor = ThreadPoolTaskExecutor().apply {
        corePoolSize = core
        maxPoolSize = max
        queueCapacity = queue
        threadNamePrefix = "task-exec-"
        setTaskDecorator(ContextPropagatingTaskDecorator())
        setRejectedExecutionHandler(ThreadPoolExecutor.CallerRunsPolicy())
        initialize()
    }
}
