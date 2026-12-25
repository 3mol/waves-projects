package cc.miaooo.waves.task.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.task.dto.CreateBackgroundTaskRequest
import cc.miaooo.waves.task.dto.CreateExportTaskRequest
import cc.miaooo.waves.task.dto.CreateImportTaskRequest
import cc.miaooo.waves.task.dto.TaskResponse
import cc.miaooo.waves.task.dto.TaskRowResponse
import cc.miaooo.waves.task.enum.TaskCategory
import cc.miaooo.waves.task.enum.TaskStatus
import cc.miaooo.waves.task.security.RequirePermission
import cc.miaooo.waves.task.security.TaskPermission
import cc.miaooo.waves.task.security.enforceAnyTemplatePermission
import cc.miaooo.waves.task.security.enforceTemplatePermission
import cc.miaooo.waves.task.service.TaskService
import cc.miaooo.waves.task.sheet.ExportBindingRegistry
import cc.miaooo.waves.task.sheet.ImportBindingRegistry
import jakarta.validation.Valid
import org.springframework.core.io.InputStreamResource
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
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
 * 任务 REST 入口。创建 / 查询 / 取消 / 下载产物与导入原始文件。
 * 任务不提供删除（审计留痕），DELETE 端点已移除。
 *
 * 路由前缀 `/api/task`，经 gateway 转发（见 `waves-gateway` 的 `routes[30]`）。
 */
@RestController
@RequestMapping("/api/task")
class TaskController(
    private val taskService: TaskService,
    private val importBindingRegistry: ImportBindingRegistry,
    private val exportBindingRegistry: ExportBindingRegistry,
    private val authProperties: WavesAuthProperties,
) {

    @RequirePermission(TaskPermission.IMPORT_CREATE)
    @PostMapping("/import", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun createImport(
        @RequestPart("type") type: String,
        @RequestPart("paramsJson", required = false) paramsJson: String?,
        @RequestPart("file") file: MultipartFile,
    ): ResponseDto<TaskResponse> {
        enforceTemplatePermission(authProperties, importBindingRegistry.get(type)?.requiredPermission)
        val request = CreateImportTaskRequest(type = type, paramsJson = paramsJson ?: "")
        return ResponseDto.success(taskService.createImport(request, file))
    }

    @RequirePermission(TaskPermission.EXPORT_CREATE)
    @PostMapping("/export")
    fun createExport(@Valid @RequestBody request: CreateExportTaskRequest): ResponseDto<TaskResponse> {
        enforceAnyTemplatePermission(
            authProperties,
            exportBindingRegistry.get(request.type)?.effectiveRequiredPermissions().orEmpty(),
        )
        return ResponseDto.success(taskService.createExport(request))
    }

    @RequirePermission(TaskPermission.BACKGROUND_CREATE)
    @PostMapping("/background")
    fun createBackground(@Valid @RequestBody request: CreateBackgroundTaskRequest): ResponseDto<TaskResponse> =
        ResponseDto.success(taskService.createBackground(request))

    @RequirePermission(TaskPermission.JOB_READ)
    @GetMapping("/{taskCode}")
    fun get(@PathVariable taskCode: String): ResponseDto<TaskResponse> =
        ResponseDto.success(taskService.getByCode(taskCode))

    /** 行级明细轮询端点：导入任务每行的预检查/执行实时状态（含原始行数据）。 */
    @RequirePermission(TaskPermission.JOB_READ)
    @GetMapping("/{taskCode}/rows")
    fun rows(@PathVariable taskCode: String): ResponseDto<List<TaskRowResponse>> =
        ResponseDto.success(taskService.getRows(taskCode))

    @RequirePermission(TaskPermission.JOB_READ)
    @GetMapping
    fun list(
        @RequestParam(name = "category", required = false) category: TaskCategory?,
        @RequestParam(name = "status", required = false) status: TaskStatus?,
    ): ResponseDto<List<TaskResponse>> =
        ResponseDto.success(taskService.list(category, status))

    @RequirePermission(TaskPermission.JOB_READ)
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
    @RequirePermission(TaskPermission.JOB_READ)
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

    @RequirePermission(TaskPermission.JOB_CANCEL)
    @PostMapping("/{taskCode}/cancel")
    fun cancel(@PathVariable taskCode: String): ResponseDto<TaskResponse> =
        ResponseDto.success(taskService.cancel(taskCode, AuthContextHolder.currentUserCode()))
}
