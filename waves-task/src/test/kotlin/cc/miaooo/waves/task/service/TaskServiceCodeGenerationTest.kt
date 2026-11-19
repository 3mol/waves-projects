package cc.miaooo.waves.task.service

import cc.miaooo.waves.task.dto.CreateExportTaskRequest
import cc.miaooo.waves.task.entity.Task
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.repository.InMemoryTaskRepository
import cc.miaooo.waves.task.repository.InMemoryTaskRowResultRepository
import cc.miaooo.waves.task.service.executor.BackgroundExecutor
import cc.miaooo.waves.task.service.executor.ExportExecutor
import cc.miaooo.waves.task.service.executor.ImportExecutor
import cc.miaooo.waves.task.storage.FakeTaskStorage
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * taskCode 生成：重启后进程内计数器归零，但 DB 唯一索引仍留着当天已有编码——
 * nextCode 必须 existsByCode 查重并自增跳过，否则 INSERT 撞唯一索引。
 */
class TaskServiceCodeGenerationTest {

    @Test
    fun `nextCode skips codes already taken after restart`() {
        val repository = InMemoryTaskRepository()
        val today = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        // 模拟重启前已存在的同日任务（计数器归零后会先尝试 0001）
        repository.save(Task().apply {
            taskCode = "TASK-$today-0001"
            type = "importer.goods.sku"
            category = TaskCategory.IMPORT
            status = TaskStatus.SUCCESS
            paramsJson = "{}"
        })
        val dispatcher = TaskDispatcher(
            mock(ImportExecutor::class.java),
            mock(ExportExecutor::class.java),
            mock(BackgroundExecutor::class.java),
        )
        val service = TaskService(repository, InMemoryTaskRowResultRepository(), FakeTaskStorage(), dispatcher, TaskCancellationRegistry())

        val resp = service.createExport(CreateExportTaskRequest(type = "exporter.test"))

        assertThat(resp.taskCode).isEqualTo("TASK-$today-0002")
    }

    @Test
    fun `sequential codes under normal operation`() {
        val repository = InMemoryTaskRepository()
        val dispatcher = TaskDispatcher(
            mock(ImportExecutor::class.java),
            mock(ExportExecutor::class.java),
            mock(BackgroundExecutor::class.java),
        )
        val service = TaskService(repository, InMemoryTaskRowResultRepository(), FakeTaskStorage(), dispatcher, TaskCancellationRegistry())
        val today = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))

        val first = service.createExport(CreateExportTaskRequest(type = "exporter.test"))
        val second = service.createExport(CreateExportTaskRequest(type = "exporter.test"))

        assertThat(first.taskCode).isEqualTo("TASK-$today-0001")
        assertThat(second.taskCode).isEqualTo("TASK-$today-0002")
    }
}
