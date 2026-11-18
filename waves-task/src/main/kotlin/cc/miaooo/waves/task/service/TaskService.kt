package cc.miaooo.waves.task.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.task.dto.CreateBackgroundTaskRequest
import cc.miaooo.waves.task.dto.CreateExportTaskRequest
import cc.miaooo.waves.task.dto.CreateImportTaskRequest
import cc.miaooo.waves.task.dto.TaskResponse
import cc.miaooo.waves.task.dto.TaskRowResponse
import cc.miaooo.waves.task.entity.Task
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.repository.TaskRepository
import cc.miaooo.waves.task.repository.TaskRowResultRepository
import cc.miaooo.waves.task.storage.TaskStorage
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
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
 * - 生成 taskCode（`TASK-yyyyMMdd-NNNN`，进程内自增；入库前 existsByCode 查重，
 *   重启计数器归零后自动跳过已有序号，不撞 DB 唯一索引）
 * - IMPORT：上传 xlsx 到 storage 拿到 URL
 * - 入库后经 [TaskDispatcher]（独立 bean，Spring 代理）异步派发到 taskExecutor
 *
 * 注意：本类不开类级事务——save 各自提交后才派发，避免 @Async 线程读不到
 * 未提交的任务；executor 侧（如 [cc.miaooo.waves.task.service.executor.ImportExecutor]）
 * 按阶段/按行自管事务。
 *
 * 查询：直接走 repository。
 * 取消：仅 PENDING / RUNNING 可置 CANCELLED，executor 循环检查。
 */
@Service
class TaskService(
    private val taskRepository: TaskRepository,
    private val taskRowResultRepository: TaskRowResultRepository,
    private val storage: TaskStorage,
    private val taskDispatcher: TaskDispatcher,
    private val cancellationRegistry: TaskCancellationRegistry,
) {

    private val log = LoggerFactory.getLogger(javaClass)
    private val codeDateRef = ConcurrentHashMap<String, AtomicLong>()

    /** 创建 IMPORT 任务。file 为上传的 xlsx，由调用方传入。 */
    fun createImport(request: CreateImportTaskRequest, file: MultipartFile): TaskResponse {
        return createImport(
            type = request.type,
            paramsJson = request.paramsJson,
            // 审计溯源：记录用户上传的原始文件名
            fileName = file.originalFilename?.ifBlank { null } ?: "import.xlsx",
            stream = file.inputStream,
        )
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
            inputFileName = fileName
            this.paramsJson = paramsJson
        }
        taskRepository.save(task)
        taskDispatcher.dispatchImport(taskCode)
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
        taskDispatcher.dispatchExport(taskCode)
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
        taskDispatcher.dispatchBackground(taskCode)
        return TaskResponse.from(task)
    }

    fun getByCode(code: String): TaskResponse {
        val task = taskRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.TASK_NOT_FOUND, "任务不存在: $code")
        return TaskResponse.from(task)
    }

    /** 行级明细（前端轮询）：预检查与执行阶段的逐行实时状态。 */
    fun getRows(code: String): List<TaskRowResponse> {
        val task = taskRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.TASK_NOT_FOUND, "任务不存在: $code")
        val taskId = task.id ?: return emptyList()
        return taskRowResultRepository.findByTaskIdOrderByRowIndex(taskId).map(TaskRowResponse::from)
    }

    fun list(category: TaskCategory?, status: TaskStatus?): List<TaskResponse> =
        taskRepository.list(category, status).map(TaskResponse::from)

    fun cancel(code: String, cancelledBy: String? = null): TaskResponse {
        val task = taskRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.TASK_NOT_FOUND, "任务不存在: $code")
        if (task.status != TaskStatus.PENDING && task.status != TaskStatus.RUNNING) {
            throw BusinessException(
                BusinessException.TASK_STATUS_INVALID,
                "仅PENDING/RUNNING可取消，当前状态: ${task.status}"
            )
        }
        task.status = TaskStatus.CANCELLED
        task.cancelledBy = cancelledBy
        task.finishedAt = java.time.LocalDateTime.now()
        taskRepository.save(task)
        // 内存标记同步置位：executor 逐行检查的快速通道
        //（db profile 下 executor 侧实体来自独立短事务，也能读到，这里保证秒级可见）
        cancellationRegistry.cancel(code)
        return TaskResponse.from(task)
    }

    fun delete(code: String) {
        val task = taskRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.TASK_NOT_FOUND, "任务不存在: $code")
        if (!task.isTerminal) {
            throw BusinessException(
                BusinessException.TASK_STATUS_INVALID,
                "仅终态任务可删除，当前状态: ${task.status}"
            )
        }
        task.inputFileUrl?.let { runCatching { storage.delete(it) } }
        task.outputFileUrl?.let { runCatching { storage.delete(it) } }
        // 行级明细无外键约束（V1 风格），删除任务时显式级联清理
        task.id?.let { taskRowResultRepository.deleteByTaskId(it) }
        task.id?.let { taskRepository.deleteById(it) }
        cancellationRegistry.clear(code)
    }

    /** 下载产物 / 失败报告。返回 fileName + InputStream，由 controller 写到响应。 */
    fun openOutput(code: String): Pair<String, InputStream> {
        val task = taskRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.TASK_NOT_FOUND, "任务不存在: $code")
        val url = task.outputFileUrl
            ?: throw BusinessException(BusinessException.TASK_HAS_NO_OUTPUT, "任务无产物可下载: $code")
        val fileName = url.substringAfterLast('/').substringAfterLast('%')
        return fileName to storage.download(url)
    }

    /** 下载导入的原始文件：文件名优先用记录的原始名（审计展示），回退 URL 尾段。 */
    fun openInput(code: String): Pair<String, InputStream> {
        val task = taskRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.TASK_NOT_FOUND, "任务不存在: $code")
        val url = task.inputFileUrl
            ?: throw BusinessException(BusinessException.TASK_HAS_NO_OUTPUT, "任务无导入文件: $code")
        val fileName = task.inputFileName?.ifBlank { null } ?: url.substringAfterLast('/')
        return fileName to storage.download(url)
    }

    private fun nextCode(): String {
        val today = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        // 当天 counter；跨天自动从 0 重新开始（旧 date key 留在 map 里无副作用）
        val counter = codeDateRef.computeIfAbsent(today) { AtomicLong(0) }
        // 重启后计数器归零而 DB 的唯一索引仍留着当天已有编码：撞上就自增重试
        while (true) {
            val code = "TASK-$today-%04d".format(counter.incrementAndGet())
            if (!taskRepository.existsByCode(code)) return code
        }
    }
}
