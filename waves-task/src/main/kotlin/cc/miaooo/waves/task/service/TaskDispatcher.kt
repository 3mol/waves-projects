package cc.miaooo.waves.task.service

import cc.miaooo.waves.task.service.executor.BackgroundExecutor
import cc.miaooo.waves.task.service.executor.ExportExecutor
import cc.miaooo.waves.task.service.executor.ImportExecutor
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component

/**
 * 任务派发器。
 *
 * @Async 方法必须与调用方（[TaskService]）分属两个 bean：同类内 `this` 调用
 * 绕过 Spring 代理，@Async 完全失效——旧实现里「异步」导入实际在 HTTP 线程
 * 同步执行整个导入，TaskAsyncConfig 的线程池成为死配置。抽成独立 bean 后，
 * create* 经代理派发到 taskExecutor 线程池并立即返回。
 */
@Component
class TaskDispatcher(
    private val importExecutor: ImportExecutor,
    private val exportExecutor: ExportExecutor,
    private val backgroundExecutor: BackgroundExecutor,
) {

    @Async("taskExecutor")
    fun dispatchImport(taskCode: String) {
        importExecutor.run<Any>(taskCode)
    }

    @Async("taskExecutor")
    fun dispatchExport(taskCode: String) {
        exportExecutor.run(taskCode)
    }

    @Async("taskExecutor")
    fun dispatchBackground(taskCode: String) {
        backgroundExecutor.run(taskCode)
    }
}
