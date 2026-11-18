package cc.miaooo.waves.task.sheet

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient

/** 统一 HTTP save/查询调用器：通用导入执行与数据源搜索都经它出网（经网关）。 */
@Component
open class RestSaveInvoker(
    private val objectMapper: ObjectMapper,
    @Value("\${waves.task.save-invoker.base-url:http://localhost:8080}") private val baseUrl: String,
) {

    private val log = LoggerFactory.getLogger(javaClass)
    private val client: RestClient = RestClient.create()

    sealed interface SaveOutcome {
        /** code==200；value 为业务键（取 body.data 的首个标量字段，取不到则空串）。 */
        data class Ok(val businessId: String) : SaveOutcome

        data class Err(val reason: String) : SaveOutcome
    }

    /** 调用 save 接口，按统一 ResponseDto 契约判定成败。 */
    open fun invoke(endpoint: ImportBinding.Endpoint, body: Map<String, Any?>): SaveOutcome {
        require(endpoint.method.equals("POST", ignoreCase = true)) { "首期仅支持 POST save：${endpoint.method}" }
        return try {
            val raw = client.post()
                .uri(baseUrl + endpoint.path)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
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

    /** 数据源搜索：GET {path}?keyword=&page=&size=，归一化为 [{code, name}]。 */
    open fun search(path: String, keyword: String, size: Int = 20): List<Option> {
        return try {
            val raw = client.get()
                .uri("$baseUrl${path}?keyword={kw}&page=0&size={size}", keyword, size)
                .retrieve()
                .body(String::class.java) ?: return emptyList()
            val items = objectMapper.readTree(raw).path("data").path("items")
            if (!items.isArray) emptyList() else items.mapNotNull(::toOption)
        } catch (e: Exception) {
            log.warn("datasource search failed: path={}", path, e)
            emptyList()
        }
    }

    data class Option(val code: String, val name: String)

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
