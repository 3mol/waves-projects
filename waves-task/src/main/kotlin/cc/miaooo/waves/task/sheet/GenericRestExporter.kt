package cc.miaooo.waves.task.sheet

import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.task.excel.XlsxWriter
import cc.miaooo.waves.task.security.signTaskInternalToken
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.util.UriComponentsBuilder
import org.springframework.web.util.UriUtils
import java.io.OutputStream
import java.math.BigDecimal

/**
 * 多页签导出中单个 sheet 的绑定配置。
 */
data class ExportSheetBinding(
    /** 对应 @SheetModel.type（direction 需含 EXPORT）。 */
    val modelType: String,
    /** 接口响应 data 下该页签对应的 JSON 数组字段路径（支持点路径）。 */
    val dataField: String,
    /** 页签名称；为空时默认取对应 @SheetModel.name。 */
    val sheetName: String? = null,
    /** 列子集（property 名）；null = 全部 EXPORT 可见列。 */
    val columnSubset: List<String>? = null,
)

/**
 * 导出绑定：导出模板（[SheetModel] type）↔ 既有 list / export-view 接口的对接配置。
 *
 * 单页签导出复用 list 接口分页拉取（page 从 0 递增直到取满 total 或 items 为空），
 * items 的 JSON 字段按 [ColumnDef.target]（导出方向即响应体字段路径）反向映射成单元格。
 * 多页签导出通过 [sheets] 绑定多个 `@SheetModel`，一次拉取视图 JSON 并按页签渲染。
 */
data class ExportBinding(
    /** 对应 @SheetModel.type（多页签时为导出任务的逻辑 type）。 */
    val type: String,
    /** 接口路径：单页签为 list 接口；多页签为视图接口（支持 `{param}` 路径占位符）。 */
    val listEndpoint: String,
    /** 导出参数 → 接口查询参数映射（key 相同时可省略）。 */
    val paramMapping: Map<String, String> = emptyMap(),
    /** 服务端固定附加过滤。 */
    val defaultFilters: Map<String, String> = emptyMap(),
    /** 列子集（property 名）；null = 全部 EXPORT 可见列（首期只有默认模板）。 */
    val columnSubset: List<String>? = null,
    /** 分页大小（默认 200；测试或小数据量可调小验证分页）。 */
    val pageSize: Int = 200,
    /** 模板级防越权所需业务权限编码（如 "goods:sku:read"）。 */
    val requiredPermission: String? = null,
    /** 模板级防越权所需业务权限列表（满足任一即可，与 [requiredPermission] 合并生效）。 */
    val requiredPermissions: List<String> = emptyList(),
    /** 多页签绑定；非空时走 [MultiSheetRestExporter]。 */
    val sheets: List<ExportSheetBinding> = emptyList(),
) {
    /** 合并单权限与多权限声明，去空白去重。 */
    fun effectiveRequiredPermissions(): List<String> =
        (listOfNotNull(requiredPermission) + requiredPermissions)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
}

/** 导出绑定注册表：业务方以 @Bean 声明。 */
@Component
class ExportBindingRegistry(bindings: List<ExportBinding>) {

    private val byType: Map<String, ExportBinding> = bindings.associateBy { it.type }

    fun get(type: String): ExportBinding? = byType[type]

    fun require(type: String): ExportBinding = byType[type] ?: error("ExportBinding 未注册: $type")

    fun all(): List<ExportBinding> = byType.values.toList()
}

private val PATH_VAR_REGEX = Regex("\\{([^}]+)}")

internal fun resolveEndpointPath(
    template: String,
    params: Map<String, String>,
): Pair<String, Map<String, String>> {
    val consumed = mutableSetOf<String>()
    val resolved = PATH_VAR_REGEX.replace(template) { match ->
        val varName = match.groupValues[1]
        val value = params[varName]?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("导出缺少必要参数: $varName")
        consumed += varName
        UriUtils.encodePathSegment(value, Charsets.UTF_8)
    }
    return resolved to params.filterKeys { it !in consumed }
}

internal fun extractJsonPath(root: JsonNode?, path: String): JsonNode? {
    var value: JsonNode = root ?: return null
    path.split('.').forEach { seg ->
        value = if (value.isObject) value.path(seg) else return null
    }
    return value
}

internal fun extractCellValue(node: JsonNode?, col: ColumnDef): Any? {
    val value = extractJsonPath(node, col.target) ?: return null
    if (value.isNull || value.isMissingNode) return null
    return when {
        col.isEnum -> {
            val code = value.asText()
            col.enumValues!!.firstOrNull { it.first == code }?.second ?: code
        }
        value.isNumber -> BigDecimal(value.asText())
        else -> value.asText()
    }
}

/**
 * 描述符驱动的通用导出器：按 [ExportBinding] 分页拉 list 接口，流式渲染 xlsx。
 * DICT/enum 列把 code 反解成展示名。
 */
class GenericRestExporter(
    private val descriptor: TemplateDescriptor,
    private val binding: ExportBinding,
    objectMapper: ObjectMapper,
    private val baseUrl: String,
    private val authProperties: WavesAuthProperties? = null,
    restClientBuilder: RestClient.Builder? = null,
) : cc.miaooo.waves.task.handler.Exporter {

    private val log = LoggerFactory.getLogger(javaClass)
    private val client: RestClient = (restClientBuilder?.clone() ?: RestClient.builder()).build()
    private val mapper: ObjectMapper = objectMapper

    override val type: String = descriptor.type

    private val columns: List<ColumnDef> =
        (binding.columnSubset?.let { subset -> descriptor.columns.filter { it.property in subset } }
            ?: descriptor.columns)
            .filter { it.direction != Direction.IMPORT }

    init {
        check(columns.isNotEmpty()) { "@SheetModel ${descriptor.type} 没有任何 EXPORT 可见列" }
    }

    /** 分页拉取 list 接口，items 以 JsonNode 形式返回。 */
    override fun query(params: Map<String, String>): List<Any> {
        val (resolvedPath, remainingParams) = resolveEndpointPath(binding.listEndpoint, params)
        val query = buildMap {
            putAll(binding.defaultFilters)
            remainingParams.forEach { (k, v) -> put(binding.paramMapping[k] ?: k, v) }
        }
        val rows = ArrayList<JsonNode>()
        var page = 0
        val size = binding.pageSize
        while (true) {
            val uriBuilder = UriComponentsBuilder.fromHttpUrl(baseUrl + resolvedPath)
            query.forEach { (k, v) -> uriBuilder.queryParam(k, v) }
            uriBuilder.queryParam("page", page).queryParam("size", size)
            val raw = try {
                val spec = client.get().uri(uriBuilder.build().toUri())
                signTaskInternalToken(authProperties)?.let { token -> spec.header(AuthHeaders.HEADER_INTERNAL_TOKEN, token) }
                spec.retrieve().body(String::class.java)
            } catch (e: Exception) {
                log.warn("export list fetch failed: path={} page={}", resolvedPath, page, e)
                throw IllegalStateException("list 接口调用失败: $resolvedPath: ${e.message}")
            }
            // list 接口三种形态兼容：data 本身是数组（ResponseDto<List>）、
            // PageResponse 的 content、或 items 字段
            val dataNode = mapper.readTree(raw ?: "").path("data")
            if (dataNode.isArray) {
                // ResponseDto<List> 形态：一次拿全，无分页
                if (dataNode.size() == 0) break
                rows.addAll(dataNode)
                break
            }
            // 分页形态：PageResponse.content 或 items 字段
            val items = when {
                dataNode.path("content").isArray -> dataNode.path("content")
                else -> dataNode.path("items")
            }
            if (!items.isArray || items.size() == 0) break
            rows.addAll(items)
            if (items.size() < size) break   // 不足一页即最后一页
            page++
            if (page > MAX_PAGES) {
                log.warn("export {} reached max pages {}", type, MAX_PAGES)
                break
            }
        }
        return rows
    }

    /** items 渲染成 xlsx：target 字段路径取值，enum 反解展示名。 */
    override fun render(rows: List<Any>, out: OutputStream) {
        val headers = columns.map { it.header }
        XlsxWriter.write(out, sheetName = descriptor.name.take(28), headers = headers) { appender ->
            rows.forEach { row ->
                val node = row as? JsonNode
                appender.addRow(columns.map { col -> extractCellValue(node, col) })
            }
        }
    }

    private companion object {
        const val MAX_PAGES = 500
    }
}

/**
 * 多页签导出器：单次请求拉取包含多个数组字段的视图 JSON，并在同一个工作簿中输出多个页签。
 */
class MultiSheetRestExporter(
    sheetDescriptors: List<Pair<TemplateDescriptor, ExportSheetBinding>>,
    private val binding: ExportBinding,
    objectMapper: ObjectMapper,
    private val baseUrl: String,
    private val authProperties: WavesAuthProperties? = null,
    restClientBuilder: RestClient.Builder? = null,
) : cc.miaooo.waves.task.handler.Exporter {

    private data class SheetDef(
        val sheetName: String,
        val dataField: String,
        val columns: List<ColumnDef>,
    )

    private data class SheetRowEntry(
        val sheetIndex: Int,
        val rowNode: JsonNode,
    )

    private val log = LoggerFactory.getLogger(javaClass)
    private val client: RestClient = (restClientBuilder?.clone() ?: RestClient.builder()).build()
    private val mapper: ObjectMapper = objectMapper

    override val type: String = binding.type

    private val sheetDefs: List<SheetDef> = sheetDescriptors.map { (descriptor, sheetBinding) ->
        val cols = (sheetBinding.columnSubset?.let { subset -> descriptor.columns.filter { it.property in subset } }
            ?: descriptor.columns)
            .filter { it.direction != Direction.IMPORT }
        check(cols.isNotEmpty()) { "@SheetModel ${descriptor.type} 没有任何 EXPORT 可见列" }
        SheetDef(
            sheetName = (sheetBinding.sheetName?.ifBlank { null } ?: descriptor.name).take(28),
            dataField = sheetBinding.dataField,
            columns = cols,
        )
    }

    init {
        check(sheetDefs.isNotEmpty()) { "ExportBinding ${binding.type} 至少需要一个 sheet" }
    }

    override fun query(params: Map<String, String>): List<Any> {
        val (resolvedPath, remainingParams) = resolveEndpointPath(binding.listEndpoint, params)
        val uriBuilder = UriComponentsBuilder.fromHttpUrl(baseUrl + resolvedPath)
        buildMap {
            putAll(binding.defaultFilters)
            remainingParams.forEach { (k, v) -> put(binding.paramMapping[k] ?: k, v) }
        }.forEach { (k, v) -> uriBuilder.queryParam(k, v) }

        val raw = try {
            val spec = client.get().uri(uriBuilder.build().toUri())
            signTaskInternalToken(authProperties)?.let { token -> spec.header(AuthHeaders.HEADER_INTERNAL_TOKEN, token) }
            spec.retrieve().body(String::class.java)
        } catch (e: Exception) {
            log.warn("multi-sheet export fetch failed: path={}", resolvedPath, e)
            throw IllegalStateException("导出视图接口调用失败: $resolvedPath: ${e.message}")
        }

        val dataNode = mapper.readTree(raw ?: "").path("data")
        val entries = ArrayList<SheetRowEntry>()
        sheetDefs.forEachIndexed { idx, def ->
            val arr = extractJsonPath(dataNode, def.dataField)
            if (arr != null && arr.isArray) {
                arr.forEach { item -> entries += SheetRowEntry(idx, item) }
            }
        }
        return entries
    }

    override fun render(rows: List<Any>, out: OutputStream) {
        val grouped = rows.filterIsInstance<SheetRowEntry>().groupBy { it.sheetIndex }
        val specs = sheetDefs.mapIndexed { idx, def ->
            val sheetRows = grouped[idx].orEmpty()
            XlsxWriter.SheetSpec(
                sheetName = def.sheetName,
                headers = def.columns.map { it.header },
            ) { appender ->
                sheetRows.forEach { entry ->
                    appender.addRow(def.columns.map { col -> extractCellValue(entry.rowNode, col) })
                }
            }
        }
        XlsxWriter.writeSheets(out, specs)
    }
}
