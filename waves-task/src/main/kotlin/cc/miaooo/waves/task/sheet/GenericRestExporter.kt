package cc.miaooo.waves.task.sheet

import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.task.security.signTaskInternalToken
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.io.OutputStream
import java.math.BigDecimal

/**
 * 导出绑定：导出模板（[SheetModel] type）↔ 既有 list 接口的对接配置。
 *
 * 导出不新做查询接口，一律复用 list 接口分页拉取（page 从 0 递增直到取满
 * total 或 items 为空），items 的 JSON 字段按 [ColumnDef.target]（导出方向即
 * 响应体字段路径）反向映射成单元格。
 */
data class ExportBinding(
    /** 对应 @SheetModel.type（direction 需含 EXPORT）。 */
    val type: String,
    /** list 接口：GET {path}?param=...&page=&size=（统一 ResponseDto<PageResponse> 契约）。 */
    val listEndpoint: String,
    /** 导出参数 → list 接口查询参数映射（key 相同时可省略）。 */
    val paramMapping: Map<String, String> = emptyMap(),
    /** 服务端固定附加过滤。 */
    val defaultFilters: Map<String, String> = emptyMap(),
    /** 列子集（property 名）；null = 全部 EXPORT 可见列（首期只有默认模板）。 */
    val columnSubset: List<String>? = null,
    /** 分页大小（默认 200；测试或小数据量可调小验证分页）。 */
    val pageSize: Int = 200,
    /** 模板级防越权所需业务权限编码（如 "goods:sku:read"）。 */
    val requiredPermission: String? = null,
)

/** 导出绑定注册表：业务方以 @Bean 声明。 */
@Component
class ExportBindingRegistry(bindings: List<ExportBinding>) {

    private val byType: Map<String, ExportBinding> = bindings.associateBy { it.type }

    fun get(type: String): ExportBinding? = byType[type]

    fun require(type: String): ExportBinding = byType[type] ?: error("ExportBinding 未注册: $type")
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
        val query = buildMap {
            putAll(binding.defaultFilters)
            params.forEach { (k, v) -> put(binding.paramMapping[k] ?: k, v) }
        }
        val rows = ArrayList<JsonNode>()
        var page = 0
        val size = binding.pageSize
        while (true) {
            val uriBuilder = org.springframework.web.util.UriComponentsBuilder
                .fromHttpUrl(baseUrl + binding.listEndpoint)
            query.forEach { (k, v) -> uriBuilder.queryParam(k, v) }
            uriBuilder.queryParam("page", page).queryParam("size", size)
            val raw = try {
                val spec = client.get().uri(uriBuilder.build().toUri())
                signTaskInternalToken(authProperties)?.let { token -> spec.header(AuthHeaders.HEADER_INTERNAL_TOKEN, token) }
                spec.retrieve().body(String::class.java)
            } catch (e: Exception) {
                log.warn("export list fetch failed: path={} page={}", binding.listEndpoint, page, e)
                throw IllegalStateException("list 接口调用失败: ${binding.listEndpoint}: ${e.message}")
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
        cc.miaooo.waves.task.excel.XlsxWriter.write(out, sheetName = descriptor.name.take(28), headers = headers) { appender ->
            rows.forEach { row ->
                val node = row as? JsonNode
                appender.addRow(columns.map { col -> cellValue(node, col) })
            }
        }
    }

    private fun cellValue(node: JsonNode?, col: ColumnDef): Any? {
        var value: JsonNode = node ?: return null
        col.target.split('.').forEach { seg ->
            value = if (value.isObject) value.path(seg) else return@forEach
        }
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

    private companion object {
        const val MAX_PAGES = 500
    }
}
