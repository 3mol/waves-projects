package cc.miaooo.waves.task.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.task.dto.CreateBackgroundTaskRequest
import cc.miaooo.waves.task.dto.CreateExportTaskRequest
import cc.miaooo.waves.task.dto.CreateImportTaskRequest
import cc.miaooo.waves.task.dto.TaskResponse
import cc.miaooo.waves.task.dto.TaskRowResponse
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.service.TaskService
import jakarta.validation.Valid
import org.springframework.core.io.InputStreamResource
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

/**
 * 任务 REST 入口。8 个端点覆盖创建 / 查询 / 取消 / 删除 / 下载产物。
 *
 * 路由前缀 `/api/task`，经 gateway 转发（见 `waves-gateway` 的 `routes[30]`）。
 */
@RestController
@RequestMapping("/api/task")
class TaskController(private val taskService: TaskService) {

    @PostMapping("/import", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun createImport(
        @RequestPart("type") type: String,
        @RequestPart("paramsJson", required = false) paramsJson: String?,
        @RequestPart("file") file: MultipartFile,
    ): ResponseDto<TaskResponse> {
        val request = CreateImportTaskRequest(type = type, paramsJson = paramsJson ?: "")
        return ResponseDto.success(taskService.createImport(request, file))
    }

    @PostMapping("/export")
    fun createExport(@Valid @RequestBody request: CreateExportTaskRequest): ResponseDto<TaskResponse> =
        ResponseDto.success(taskService.createExport(request))

    @PostMapping("/background")
    fun createBackground(@Valid @RequestBody request: CreateBackgroundTaskRequest): ResponseDto<TaskResponse> =
        ResponseDto.success(taskService.createBackground(request))

    @GetMapping("/{taskCode}")
    fun get(@PathVariable taskCode: String): ResponseDto<TaskResponse> =
        ResponseDto.success(taskService.getByCode(taskCode))

    /** 行级明细轮询端点：导入任务每行的预检查/执行实时状态（含原始行数据）。 */
    @GetMapping("/{taskCode}/rows")
    fun rows(@PathVariable taskCode: String): ResponseDto<List<TaskRowResponse>> =
        ResponseDto.success(taskService.getRows(taskCode))

    @GetMapping
    fun list(
        @RequestParam(name = "category", required = false) category: TaskCategory?,
        @RequestParam(name = "status", required = false) status: TaskStatus?,
    ): ResponseDto<List<TaskResponse>> =
        ResponseDto.success(taskService.list(category, status))

    @GetMapping("/{taskCode}/result")
    fun downloadResult(@PathVariable taskCode: String): ResponseEntity<InputStreamResource> {
        val (fileName, stream) = taskService.openOutput(taskCode)
        val contentType = if (fileName.endsWith(".xlsx")) {
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
        } else {
            MediaType.APPLICATION_OCTET_STREAM
        }
        return ResponseEntity.ok()
            .contentType(contentType)
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"$fileName\"")
            .body(InputStreamResource(stream))
    }

    /** 下载导入的原始文件（审计溯源：multipart 路径即用户上传的原文件）。 */
    @GetMapping("/{taskCode}/input")
    fun downloadInput(@PathVariable taskCode: String): ResponseEntity<InputStreamResource> {
        val (fileName, stream) = taskService.openInput(taskCode)
        val contentType = if (fileName.endsWith(".xlsx")) {
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
        } else {
            MediaType.APPLICATION_OCTET_STREAM
        }
        return ResponseEntity.ok()
            .contentType(contentType)
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"$fileName\"")
            .body(InputStreamResource(stream))
    }

    @PostMapping("/{taskCode}/cancel")
    fun cancel(@PathVariable taskCode: String): ResponseDto<TaskResponse> =
        ResponseDto.success(taskService.cancel(taskCode))

    @DeleteMapping("/{taskCode}")
    fun delete(@PathVariable taskCode: String): ResponseDto<Unit> {
        taskService.delete(taskCode)
        return ResponseDto.success(Unit)
    }
}
