package cc.miaooo.waves.task.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.common.security.WavesAccessDeniedException
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.task.security.RequirePermission
import cc.miaooo.waves.task.security.TaskPermission
import cc.miaooo.waves.task.security.enforceAnyTemplatePermission
import cc.miaooo.waves.task.security.enforceTemplatePermission
import cc.miaooo.waves.task.service.TaskService
import cc.miaooo.waves.task.sheet.ColumnDef
import cc.miaooo.waves.task.sheet.ExportBindingRegistry
import cc.miaooo.waves.task.sheet.ImportBindingRegistry
import cc.miaooo.waves.task.sheet.RestSaveInvoker
import cc.miaooo.waves.task.sheet.SheetModelRegistry
import cc.miaooo.waves.task.sheet.TemplateDescriptor
import cc.miaooo.waves.task.sheet.TemplateXlsxWriter
import jakarta.validation.constraints.NotBlank
import org.springframework.beans.factory.annotation.Value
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
import org.springframework.web.bind.annotation.RestController
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * 模板与页面表格导入入口（`docs/import-export-framework-design.md` §4/§5）。
 *
 * - GET  /api/task/template               模板列表
 * - GET  /api/task/template/{type}        描述符 JSON（页面表格渲染契约）
 * - GET  /api/task/template/{type}/file   xlsx 模板下载（第二行示例行 + enum 下拉）
 * - POST /api/task/import-rows            页面表格导入（JSON 行，复用文件导入任务管线）
 * - GET  /api/task/datasource             数据源搜索代理（path 白名单 + 响应归一化）
 */
@RestController
@RequestMapping("/api/task")
class TemplateController(
    private val modelRegistry: SheetModelRegistry,
    private val importBindingRegistry: ImportBindingRegistry,
    private val exportBindingRegistry: ExportBindingRegistry,
    private val saveInvoker: RestSaveInvoker,
    private val taskService: TaskService,
    private val authProperties: WavesAuthProperties,
    @Value("\${waves.task.import.max-rows:1000}") private val maxRows: Int,
) {

    @RequirePermission(TaskPermission.JOB_READ, TaskPermission.IMPORT_CREATE, TaskPermission.EXPORT_CREATE)
    @GetMapping("/template")
    fun list(): ResponseDto<List<TemplateSummary>> {
        val childSheetTypes = exportBindingRegistry.all()
            .flatMap { it.sheets.map { s -> s.modelType } }
            .toSet()
        val visible = modelRegistry.all().filter { model ->
            model.type !in childSheetTypes ||
                importBindingRegistry.get(model.type) != null ||
                exportBindingRegistry.get(model.type) != null
        }
        return ResponseDto.success(
            visible.map { TemplateSummary(it.type, it.name, it.columns.size) },
        )
    }

    @RequirePermission(TaskPermission.JOB_READ, TaskPermission.IMPORT_CREATE, TaskPermission.EXPORT_CREATE)
    @GetMapping("/template/{type}")
    fun descriptor(@PathVariable type: String): ResponseDto<TemplateDescriptorDto> {
        val d = modelRegistry.get(type) ?: throw templateNotFound(type)
        enforceAnyTemplatePermission(
            authProperties,
            listOfNotNull(importBindingRegistry.get(type)?.requiredPermission) +
                exportBindingRegistry.get(type)?.effectiveRequiredPermissions().orEmpty(),
        )
        return ResponseDto.success(TemplateDescriptorDto(d.type, d.name, d.columns.map { TemplateDescriptorDto.ColumnDto.from(it) }))
    }

    @RequirePermission(TaskPermission.IMPORT_CREATE)
    @GetMapping("/template/{type}/file")
    fun download(@PathVariable type: String): ResponseEntity<InputStreamResource> {
        val d = modelRegistry.get(type) ?: throw templateNotFound(type)
        enforceTemplatePermission(authProperties, importBindingRegistry.get(type)?.requiredPermission)
        val out = ByteArrayOutputStream()
        TemplateXlsxWriter.write(out, d)
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"template-${d.type}.xlsx\"")
            .body(InputStreamResource(ByteArrayInputStream(out.toByteArray())))
    }

    /** 页面表格导入：行数据按表头名或属性名给值，服务端转成 xlsx 后走既有任务管线。 */
    @RequirePermission(TaskPermission.IMPORT_CREATE)
    @PostMapping("/import-rows")
    fun importRows(@RequestBody request: ImportRowsRequest): ResponseDto<cc.miaooo.waves.task.dto.TaskResponse> {
        // 行数闸门：行级明细与预检查的成本上界
        if (request.rows.size > maxRows) {
            throw BusinessException(
                BusinessException.TASK_IMPORT_ROWS_LIMIT_EXCEEDED,
                "导入行数超上限: ${request.rows.size} > $maxRows",
            )
        }
        val d = modelRegistry.get(request.type) ?: throw templateNotFound(request.type)
        enforceTemplatePermission(authProperties, importBindingRegistry.get(request.type)?.requiredPermission)
        val headers = d.importColumns.map { it.header }
        val out = ByteArrayOutputStream()
        cc.miaooo.waves.task.excel.XlsxWriter.write(out, sheetName = "import", headers = headers) { appender ->
            request.rows.forEach { row ->
                appender.addRow(headers.map { h -> row[h] ?: row[d.column(headerToProperty(d, h))?.property] })
            }
        }
        val response = taskService.createImport(
            type = request.type,
            paramsJson = "",
            fileName = "import-rows.xlsx",
            stream = ByteArrayInputStream(out.toByteArray()),
        )
        return ResponseDto.success(response)
    }

    /**
     * 数据源搜索代理：path 必须是某个模板声明过的 dataSource（白名单）；
     * mode 透传下游（fuzzy/exact，见 RestSaveInvoker.search 注释）。
     */
    @RequirePermission(TaskPermission.IMPORT_CREATE)
    @GetMapping("/datasource")
    fun datasource(
        @RequestParam path: String,
        @RequestParam(required = false, defaultValue = "") keyword: String,
        @RequestParam(defaultValue = "fuzzy") mode: String,
    ): ResponseDto<List<RestSaveInvoker.Option>> {
        if (path !in modelRegistry.dataSourcePaths()) {
            throw BusinessException(
                BusinessException.TASK_DATASOURCE_NOT_ALLOWED,
                "数据源 path 未在任何模板中声明: $path",
            )
        }
        enforceDataSourcePermission(path)
        return ResponseDto.success(saveInvoker.search(path, keyword, mode))
    }

    /** 批量存在性代理（在线表格整列校验用）：同样受 path 白名单约束。 */
    @RequirePermission(TaskPermission.IMPORT_CREATE)
    @PostMapping("/datasource-existence")
    fun datasourceExistence(@RequestBody request: DatasourceExistenceRequest): ResponseDto<List<RestSaveInvoker.ExistenceHit>> {
        if (request.path !in modelRegistry.dataSourcePaths()) {
            throw BusinessException(
                BusinessException.TASK_DATASOURCE_NOT_ALLOWED,
                "数据源 path 未在任何模板中声明: ${request.path}",
            )
        }
        enforceDataSourcePermission(request.path)
        return ResponseDto.success(saveInvoker.existenceBatch(request.path, request.values))
    }

    private fun enforceDataSourcePermission(path: String) {
        if (!authProperties.enforce) return
        val requiredPerms = modelRegistry.all()
            .filter { desc -> desc.columns.any { it.dataSource == path } }
            .map { desc -> importBindingRegistry.get(desc.type)?.requiredPermission }
        if (requiredPerms.isEmpty()) return
        if (requiredPerms.any { perm -> perm.isNullOrBlank() || AuthContextHolder.get()?.hasPermission(perm) == true }) {
            return
        }
        val needed = requiredPerms.filterNotNull().distinct()
        throw WavesAccessDeniedException("无权访问此模板数据源: 需要权限 $needed")
    }

    data class DatasourceExistenceRequest(
        val path: String,
        val values: List<String>,
    )

    private fun headerToProperty(d: TemplateDescriptor, header: String): String =
        d.columns.firstOrNull { it.header == header }?.property ?: header

    private fun templateNotFound(type: String) = BusinessException(
        BusinessException.TASK_TEMPLATE_NOT_FOUND, "模板不存在: $type",
    )

    data class TemplateSummary(val type: String, val name: String, val columns: Int)

    data class TemplateDescriptorDto(val type: String, val name: String, val columns: List<ColumnDto>) {
        data class ColumnDto(
            val order: Int,
            val header: String,
            val required: Boolean,
            val dataType: String,
            val example: String,
            val dataSource: String?,
            val enumValues: List<OptionDto>?,
        ) {
            data class OptionDto(val code: String, val name: String)

            companion object {
                fun from(c: ColumnDef) = ColumnDto(
                    order = c.order,
                    header = c.header,
                    required = c.required,
                    dataType = c.dataType.name,
                    example = c.example,
                    dataSource = c.dataSource,
                    enumValues = c.enumValues?.map { OptionDto(it.first, it.second) },
                )
            }
        }
    }

    data class ImportRowsRequest(
        @field:NotBlank val type: String,
        val rows: List<Map<String, String?>>,
    )
}
