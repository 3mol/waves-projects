package cc.miaooo.waves.task.service

import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.repository.InMemoryTaskRepository
import cc.miaooo.waves.task.repository.InMemoryTaskRowResultRepository
import cc.miaooo.waves.task.repository.TaskRepository
import cc.miaooo.waves.task.service.executor.BackgroundExecutor
import cc.miaooo.waves.task.service.executor.ExportExecutor
import cc.miaooo.waves.task.service.executor.ImportExecutor
import cc.miaooo.waves.task.storage.FakeTaskStorage
import cc.miaooo.waves.task.storage.TaskStorage
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito.mock
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.context.junit.jupiter.SpringExtension
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * @Async 经代理派发：create* 立即返回（任务未终结），导入在 taskExecutor
 * 线程池执行——此前 dispatch* 与 create* 同类 this 调用绕过代理，
 * 整个导入在 HTTP 线程同步执行完。
 */
@ExtendWith(SpringExtension::class)
@ContextConfiguration(classes = [TaskAsyncConfig::class, TaskServiceAsyncDispatchTest.Beans::class])
class TaskServiceAsyncDispatchTest {

    @Autowired private lateinit var taskService: TaskService
    @Autowired private lateinit var importExecutor: ImportExecutor

    @Configuration
    class Beans {
        @Bean fun taskRepository(): TaskRepository = InMemoryTaskRepository()
        @Bean fun storage(): TaskStorage = FakeTaskStorage()
        @Bean fun importExecutor(): ImportExecutor = mock(ImportExecutor::class.java)
        @Bean fun exportExecutor(): ExportExecutor = mock(ExportExecutor::class.java)
        @Bean fun backgroundExecutor(): BackgroundExecutor = mock(BackgroundExecutor::class.java)
        @Bean fun taskDispatcher(
            importExecutor: ImportExecutor,
            exportExecutor: ExportExecutor,
            backgroundExecutor: BackgroundExecutor,
        ) = TaskDispatcher(importExecutor, exportExecutor, backgroundExecutor)
        @Bean fun cancellationRegistry() = TaskCancellationRegistry()
        @Bean fun taskService(
            taskRepository: TaskRepository,
            storage: TaskStorage,
            taskDispatcher: TaskDispatcher,
            cancellationRegistry: TaskCancellationRegistry,
        ) = TaskService(taskRepository, InMemoryTaskRowResultRepository(), storage, taskDispatcher, cancellationRegistry)
    }

    @Test
    fun `createImport returns while task is not terminal and dispatch runs on taskExecutor thread`() {
        val dispatchStarted = CountDownLatch(1)
        val dispatchFinish = CountDownLatch(1)
        val dispatchThreadName = AtomicReference<String>()
        org.mockito.Mockito.doAnswer {
            dispatchThreadName.set(Thread.currentThread().name)
            dispatchStarted.countDown()
            dispatchFinish.await(10, TimeUnit.SECONDS)
            null
        }.`when`(importExecutor).run<Any>(org.mockito.ArgumentMatchers.any() ?: "TASK-UNUSED")

        val resp = taskService.createImport(
            type = "importer.goods.sku",
            paramsJson = "{}",
            fileName = "in.xlsx",
            stream = ByteArrayInputStream(ByteArray(0)),
        )

        // create* 返回时任务未终结（仍在 PENDING，导入在另一线程进行）
        assertThat(resp.status).isEqualTo(TaskStatus.PENDING)
        // 派发确实发生在 taskExecutor 线程池（经代理异步执行）
        assertThat(dispatchStarted.await(10, TimeUnit.SECONDS)).isTrue()
        assertThat(dispatchThreadName.get()).startsWith("task-exec-")
        dispatchFinish.countDown()
    }
}
