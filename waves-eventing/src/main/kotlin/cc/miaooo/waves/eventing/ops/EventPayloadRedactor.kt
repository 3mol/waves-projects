package cc.miaooo.waves.eventing.ops

import cc.miaooo.waves.common.secret.SecretMasker
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.fasterxml.jackson.databind.node.TextNode

/**
 * 运维接口（Outbox / DLT）事件体敏感字段只读脱敏器。
 *
 * - 仅在对外 REST 响应阶段调用，绝不修改数据库原文，也不影响 Outbox 重试或 DLT 重放投递真实凭证；
 * - 仅使用 Jackson 树模型（无 Kotlin 反射），兼容 GraalVM Native Image；
 * - 若 JSON 非法（如 DLT 毒丸原始字节）或未命中任何敏感字段，直接原样返回。
 */
object EventPayloadRedactor {

    private val objectMapper = ObjectMapper()

    private val SENSITIVE_FIELDS = setOf(
        "secretapikey",
        "clientsecret",
        "refreshtoken",
        "accesstoken",
        "apisecretkey",
        "certid",
        "password",
        "secret",
        "token",
    )

    fun redact(payloadJson: String): String {
        if (payloadJson.isBlank()) return payloadJson
        val root = runCatching { objectMapper.readTree(payloadJson) }.getOrNull() ?: return payloadJson
        return if (redactNode(root)) {
            objectMapper.writeValueAsString(root)
        } else {
            payloadJson
        }
    }

    private fun redactNode(node: JsonNode): Boolean {
        var changed = false
        when (node) {
            is ObjectNode -> {
                val fields = node.fields()
                while (fields.hasNext()) {
                    val entry = fields.next()
                    val value = entry.value
                    if (entry.key.lowercase() in SENSITIVE_FIELDS && value is TextNode) {
                        val raw = value.asText()
                        if (raw.isNotBlank()) {
                            entry.setValue(TextNode(SecretMasker.mask(raw)))
                            changed = true
                        }
                    } else if (redactNode(value)) {
                        changed = true
                    }
                }
            }
            is ArrayNode -> {
                for (child in node) {
                    if (redactNode(child)) {
                        changed = true
                    }
                }
            }
        }
        return changed
    }
}
