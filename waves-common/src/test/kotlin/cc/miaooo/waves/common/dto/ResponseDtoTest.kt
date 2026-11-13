package cc.miaooo.waves.common.dto

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.full.memberProperties

/**
 * ResponseDto 契约单测（#26）：全部 10 个服务的对外信封。
 * 字段名集合精确快照——改字段名立刻红；工厂行为与 JSON 形状锁定消费方（含前端 Zod schema）的解析假设。
 */
class ResponseDtoTest {

    @Test
    fun `field contract is exactly code, message and data`() {
        assertThat(ResponseDto::class.memberProperties.map { it.name })
            .containsExactlyInAnyOrder("code", "message", "data")
    }

    @Test
    fun `success factory produces code 200 with data`() {
        val response = ResponseDto.success(mapOf("skuCode" to "SKU-1"))

        assertThat(response.code).isEqualTo(200)
        assertThat(response.message).isEqualTo("success")
        assertThat(response.data).isEqualTo(mapOf("skuCode" to "SKU-1"))

        val withMessage = ResponseDto.success("created", "x")
        assertThat(withMessage.code).isEqualTo(200)
        assertThat(withMessage.message).isEqualTo("created")
    }

    @Test
    fun `error factory produces non-200 code`() {
        val response = ResponseDto.error<String>(code = 6002, message = "编码已存在")

        assertThat(response.code).isEqualTo(6002)
        assertThat(response.message).isEqualTo("编码已存在")
        assertThat(response.data).isNull()
    }

    @Test
    fun `serializes to code-message-data json envelope`() {
        val mapper = jacksonObjectMapper()
        val original = ResponseDto.success("ok", listOf("a", "b"))

        val json = mapper.writeValueAsString(original)
        val node = mapper.readTree(json)

        assertThat(node.toPrettyString()).isEqualTo(
            """
            {
              "code" : 200,
              "message" : "ok",
              "data" : [ "a", "b" ]
            }
            """.trimIndent()
        )
        @Suppress("UNCHECKED_CAST")
        val roundTripped = mapper.readValue(json, ResponseDto::class.java) as ResponseDto<List<String>>
        assertThat(roundTripped).isEqualTo(original)
    }
}
