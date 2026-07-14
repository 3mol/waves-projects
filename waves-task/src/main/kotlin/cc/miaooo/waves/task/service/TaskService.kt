package cc.miaooo.waves.task.service

import cc.miaooo.waves.task.dto.CreateBackgroundTaskRequest
import cc.miaooo.waves.task.dto.CreateExportTaskRequest
import cc.miaooo.waves.task.dto.CreateImportTaskRequest
import cc.miaooo.waves.task.dto.TaskResponse
import cc.miaooo.waves.task.entity.Task
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.repository.TaskRepository
import cc.miaooo.waves.task.service.executor.BackgroundExecutor
import cc.miaooo.waves.task.service.executor.ExportExecutor
import cc.miaooo.waves.task.service.executor.ImportExecutor
import cc.miaooo.waves.task.storage.TaskStorage
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import java.io.InputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * 任务生命周期 + 状态机编排。
 *
 * 创建：
 * - 生成 taskCode（`TASK-yyyyMMdd-NNNN`，进程内自增）
 * - IMPORT：上传 xlsx 到 storage 拿到 URL
 * - 入库后立即异步派发到 [taskExecutor]
 *
 * 查询：直接走 repository。
 * 取消：仅 PENDING / RUNNING 可置 CANCELLED，executor 循环检查。
 */
@Service
@Transactional
class TaskService(
    private val taskRepository: TaskRepository,
    private val storage: TaskStorage,
    private val importExecutor: ImportExecutor,
    private val exportExecutor: ExportExecutor,
    private val backgroundExecutor: BackgroundExecutor,
    @Qualifier("taskExecutor") private val taskExecutor: java.util.concurrent.Executor,
) {

    private val log = LoggerFactory.getLogger(javaClass)
    private val codeDateRef = ConcurrentHashMap<String, AtomicLong>()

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

    /** 创建 IMPORT 任务。file 为上传的 xlsx，由调用方传入。 */
    fun createImport(request: CreateImportTaskRequest, file: MultipartFile): TaskResponse {
        val taskCode = nextCode()
        val key = storage.generateKey(taskCode, "input")
        val inputUrl = file.inputStream.use { storage.upload(it, key) }
        val task = Task().apply {
            this.taskCode = taskCode
            type = request.type
            category = TaskCategory.IMPORT
            status = TaskStatus.PENDING
            inputFileUrl = inputUrl
            paramsJson = request.paramsJson
        }
        taskRepository.save(task)
        dispatchImport(taskCode)
        return TaskResponse.from(task)
    }

    /** 测试用：用 InputStream 直接上传（绕开 MultipartFile）。 */
    fun createImport(type: String, paramsJson: String, fileName: String, stream: InputStream): TaskResponse {
        val taskCode = nextCode()
        val key = storage.generateKey(taskCode, "input")
        val inputUrl = stream.use { storage.upload(it, key) }
        val task = Task().apply {
            this.taskCode = taskCode
            this.type = type
            category = TaskCategory.IMPORT
            status = TaskStatus.PENDING
            inputFileUrl = inputUrl
            this.paramsJson = paramsJson
        }
        taskRepository.save(task)
        dispatchImport(taskCode)
        return TaskResponse.from(task)
    }

    fun createExport(request: CreateExportTaskRequest): TaskResponse {
        val taskCode = nextCode()
        val task = Task().apply {
            this.taskCode = taskCode
            type = request.type
            category = TaskCategory.EXPORT
            status = TaskStatus.PENDING
            paramsJson = request.paramsJson
        }
        taskRepository.save(task)
        dispatchExport(taskCode)
        return TaskResponse.from(task)
    }

    fun createBackground(request: CreateBackgroundTaskRequest): TaskResponse {
        val taskCode = nextCode()
        val task = Task().apply {
            this.taskCode = taskCode
            type = request.type
            category = TaskCategory.BACKGROUND
            status = TaskStatus.PENDING
            paramsJson = request.paramsJson
        }
        taskRepository.save(task)
        dispatchBackground(taskCode)
        return TaskResponse.from(task)
    }

    fun getByCode(code: String): TaskResponse {
        val task = taskRepository.findByCode(code)
            ?: error("task not found: $code")
        return TaskResponse.from(task)
    }

    fun list(category: TaskCategory?, status: TaskStatus?): List<TaskResponse> =
        taskRepository.list(category, status).map(TaskResponse::from)

    fun cancel(code: String, cancelledBy: String? = null): TaskResponse {
        val task = taskRepository.findByCode(code)
            ?: error("task not found: $code")
        if (task.status != TaskStatus.PENDING && task.status != TaskStatus.RUNNING) {
            error("only PENDING/RUNNING can be cancelled, current=${task.status}")
        }
        task.status = TaskStatus.CANCELLED
        task.cancelledBy = cancelledBy
        task.finishedAt = java.time.LocalDateTime.now()
        taskRepository.save(task)
        return TaskResponse.from(task)
    }

    fun delete(code: String) {
        val task = taskRepository.findByCode(code)
            ?: error("task not found: $code")
        if (!task.isTerminal) error("only terminal task can be deleted, current=${task.status}")
        task.inputFileUrl?.let { runCatching { storage.delete(it) } }
        task.outputFileUrl?.let { runCatching { storage.delete(it) } }
        task.id?.let { taskRepository.deleteById(it) }
    }

    /** 下载产物 / 失败报告。返回 fileName + InputStream，由 controller 写到响应。 */
    fun openOutput(code: String): Pair<String, InputStream> {
        val task = taskRepository.findByCode(code)
            ?: error("task not found: $code")
        val url = task.outputFileUrl ?: error("task has no output: $code")
        val fileName = url.substringAfterLast('/').substringAfterLast('%')
        return fileName to storage.download(url)
    }

    private fun nextCode(): String {
        val today = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        // 当天 counter；跨天自动从 0 重新开始（旧 date key 留在 map 里无副作用）
        val counter = codeDateRef.computeIfAbsent(today) { AtomicLong(0) }.incrementAndGet()
        return "TASK-$today-%04d".format(counter)
    }
}
