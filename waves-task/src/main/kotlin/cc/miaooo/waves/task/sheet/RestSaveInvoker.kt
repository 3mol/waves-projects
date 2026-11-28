package cc.miaooo.waves.task.sheet

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.task.security.signTaskInternalToken
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient

/** 统一 HTTP save/查询调用器：通用导入执行与数据源搜索都经它出网（经网关）。 */
@Component
open class RestSaveInvoker @Autowired constructor(
    private val objectMapper: ObjectMapper,
    @Value("\${waves.task.save-invoker.base-url:http://localhost:8080}") private val baseUrl: String,
    private val authProperties: WavesAuthProperties? = null,
    restClientBuilder: RestClient.Builder? = null,
) {

    constructor(objectMapper: ObjectMapper, baseUrl: String) : this(objectMapper, baseUrl, null, null)

    private val log = LoggerFactory.getLogger(javaClass)
    private val client: RestClient = (restClientBuilder?.clone() ?: RestClient.builder()).build()

    sealed interface SaveOutcome {
        /** code==200；value 为业务键（取 body.data 的首个标量字段，取不到则空串）。 */
        data class Ok(val businessId: String) : SaveOutcome

        data class Err(val reason: String) : SaveOutcome
    }

    /** 调用 save 接口，按统一 ResponseDto 契约判定成败。 */
    open fun invoke(endpoint: ImportBinding.Endpoint, body: Map<String, Any?>): SaveOutcome {
        require(endpoint.method.equals("POST", ignoreCase = true)) { "首期仅支持 POST save：${endpoint.method}" }
        return try {
            val spec = client.post()
                .uri(baseUrl + endpoint.path)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
            signTaskInternalToken(authProperties)?.let { token -> spec.header(AuthHeaders.HEADER_INTERNAL_TOKEN, token) }
            val raw = spec.retrieve()
                .body(String::class.java) ?: return SaveOutcome.Err("save 接口返回空 body: ${endpoint.path}")
            val node: JsonNode = objectMapper.readTree(raw)
            val code = node.path("code").asInt(-1)
            if (code == 200) SaveOutcome.Ok(businessIdOf(node.path("data"))) else SaveOutcome.Err(
                "save 接口返回失败: ${endpoint.path} code=$code message=${node.path("message").asText()}"
            )
        } catch (e: Exception) {
            log.warn("save invoke failed: path={}", endpoint.path, e)
            SaveOutcome.Err(e.message ?: e::class.simpleName ?: "unknown")
        }
    }

    /**
     * 数据源搜索：GET {path}?keyword=&page=&size=，归一化为 [{code, name}]。
     * mode 透传给下游（fuzzy 模糊 limit 截断 / exact 精确匹配 0..1 条——失焦存在性
     * 校验必须走 exact：模糊 + 前端比对会被 limit 截断误判「不存在」）。
     * 响应三形态兼容（与 ExportBinding 的兼容先例一致）：data.items / data 数组 / data.content。
     */
    open fun search(path: String, keyword: String, mode: String = "fuzzy", size: Int = 10): List<Option> {
        return try {
            val spec = client.get()
                .uri("$baseUrl${path}?keyword={kw}&mode={mode}&page=0&size={size}", keyword, mode, size)
            signTaskInternalToken(authProperties)?.let { token -> spec.header(AuthHeaders.HEADER_INTERNAL_TOKEN, token) }
            val raw = spec.retrieve()
                .body(String::class.java) ?: return emptyList()
            val data = objectMapper.readTree(raw).path("data")
            val items = when {
                data.path("items").isArray -> data.path("items")
                data.isArray -> data
                data.path("content").isArray -> data.path("content")
                else -> return emptyList()
            }
            items.mapNotNull(::toOption)
        } catch (e: Exception) {
            log.warn("datasource search failed: path={}", path, e)
            emptyList()
        }
    }

    data class Option(val code: String, val name: String)

    /** 批量存在性命中的单项：value + 是否存在（+展示名）。 */
    data class ExistenceHit(val value: String, val exists: Boolean, val label: String? = null)

    /**
     * 批量存在性（在线表格整列校验用）：POST {"values":[...]} 到与 GET 检索相同的 path，
     * data 为与 values 等长同序的 [{value, exists, label?}]。
     * 失败抛 BusinessException(7006)——与 search 的吞错语义不同：存在性检查静默失败
     * 等于放行错误数据，调用方需要可感知（前端捕获后跳过本次标红，不打扰录入）。
     */
    open fun existenceBatch(path: String, values: List<String>): List<ExistenceHit> {
        val raw = try {
            val spec = client.post()
                .uri(baseUrl + path)
                .contentType(MediaType.APPLICATION_JSON)
                .body(mapOf("values" to values))
            signTaskInternalToken(authProperties)?.let { token -> spec.header(AuthHeaders.HEADER_INTERNAL_TOKEN, token) }
            spec.retrieve()
                .body(String::class.java)
                ?: throw BusinessException(BusinessException.TASK_PRECHECK_REMOTE_FAILED, "存在性接口返回空 body: $path")
        } catch (e: BusinessException) {
            throw e
        } catch (e: Exception) {
            log.warn("datasource existence failed: path={}", path, e)
            throw BusinessException(BusinessException.TASK_PRECHECK_REMOTE_FAILED, "存在性接口调用失败: $path (${e.message})")
        }
        val node = objectMapper.readTree(raw)
        val code = node.path("code").asInt(-1)
        if (code != 200) {
            throw BusinessException(BusinessException.TASK_PRECHECK_REMOTE_FAILED, "存在性接口返回失败: $path code=$code message=${node.path("message").asText()}")
        }
        val data = node.path("data")
        if (!data.isArray || data.size() != values.size) {
            // 等长同序是对位格子的契约基础，长度不符无法归位只能整体失败
            throw BusinessException(
                BusinessException.TASK_PRECHECK_REMOTE_FAILED,
                "存在性接口返回数量不符: path=$path 期望=${values.size} 实际=${if (data.isArray) data.size() else -1}",
            )
        }
        return data.map { item ->
            ExistenceHit(
                value = item.path("value").asText(""),
                exists = item.path("exists").asBoolean(false),
                label = item.path("name").asText(null) ?: item.path("label").asText(null),
            )
        }
    }

    /** 批量校验的单行结果：ok=false 时 message 携带数据源侧的违规原因。 */
    data class RowCheck(val ok: Boolean, val message: String?)

    /**
     * 批量保存前校验（导入预检查）：POST {"items":[...]}，data 为与 items 等长同序的
     * [{ok, message?}]。与 [search] 的吞错语义刻意不同——校验失败必须抛
     * [BusinessException]（7006）：静默失败会让调用方把「查不了」当「没问题」，
     * 预检查形同虚设；调用方决定降级策略。
     */
    open fun validateBatch(endpoint: ImportBinding.Endpoint, bodies: List<Map<String, Any?>>): List<RowCheck> {
        require(endpoint.method.equals("POST", ignoreCase = true)) { "仅支持 POST 校验接口：${endpoint.method}" }
        val raw = try {
            val spec = client.post()
                .uri(baseUrl + endpoint.path)
                .contentType(MediaType.APPLICATION_JSON)
                .body(mapOf("items" to bodies))
            signTaskInternalToken(authProperties)?.let { token -> spec.header(AuthHeaders.HEADER_INTERNAL_TOKEN, token) }
            spec.retrieve()
                .body(String::class.java)
                ?: throw BusinessException(BusinessException.TASK_PRECHECK_REMOTE_FAILED, "校验接口返回空 body: ${endpoint.path}")
        } catch (e: BusinessException) {
            throw e
        } catch (e: Exception) {
            log.warn("validate-batch invoke failed: path={}", endpoint.path, e)
            throw BusinessException(BusinessException.TASK_PRECHECK_REMOTE_FAILED, "校验接口调用失败: ${endpoint.path} (${e.message})")
        }
        val node = objectMapper.readTree(raw)
        val code = node.path("code").asInt(-1)
        if (code != 200) {
            throw BusinessException(BusinessException.TASK_PRECHECK_REMOTE_FAILED, "校验接口返回失败: ${endpoint.path} code=$code message=${node.path("message").asText()}")
        }
        val data = node.path("data")
        if (!data.isArray || data.size() != bodies.size) {
            // 等长同序是对位行的契约基础，长度不符无法归位只能整体失败
            throw BusinessException(
                BusinessException.TASK_PRECHECK_REMOTE_FAILED,
                "校验接口返回行数不符: path=${endpoint.path} 期望=${bodies.size} 实际=${if (data.isArray) data.size() else -1}",
            )
        }
        return data.map { item ->
            RowCheck(ok = item.path("ok").asBoolean(false), message = item.path("message").asText(null))
        }
    }

    private fun toOption(item: JsonNode): Option? {
        val fields = item.fieldNames().asSequence().toList()
        val codeKey = fields.firstOrNull { it.equals("code", true) }
            ?: fields.firstOrNull { it.endsWith("code", true) } ?: return null
        val nameKey = fields.firstOrNull { it.equals("name", true) }
            ?: fields.firstOrNull { it.endsWith("name", true) } ?: codeKey
        val code = item.path(codeKey).asText("")
        if (code.isEmpty()) return null
        return Option(code, item.path(nameKey).asText(code))
    }

    private fun businessIdOf(data: JsonNode): String = when {
        data.isValueNode && !data.isNull -> data.asText()
        data.isObject -> data.fields().asSequence()
            .firstOrNull { it.value.isValueNode && !it.value.isNull }?.value?.asText() ?: ""
        else -> ""
    }
}
