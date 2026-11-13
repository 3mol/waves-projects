package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.entity.BaseEntity
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.util.UUID

/**
 * DomainEvent 契约单测（#26）：eventId/occurredAt 的构造时自动填充语义，
 * 以及事件经 Jackson 序列化后的字段形状（KafkaEventPublisher 的 value 就是这段 JSON，
 * 消费方按 eventId/occurredAt/aggregateId/payload 反序列化——字段漂移应立刻红）。
 */
class DomainEventTest {

    private data class TestPayload(val skuCode: String, val quantity: Int)

    private class TestEvent(
        override val aggregateId: String,
        override val payload: TestPayload,
    ) : DomainEvent<String, TestPayload>()

    /** 消费方视角的真实事件形状：BaseEntity 的 id/createdAt/updatedAt 也在 JSON 里，
     *  事件场景消费方只读 eventId 与 occurredAt（见 DomainEvent 类注释）。
     *  时间格式与消费方 ObjectMapper 配置一致：JavaTimeModule + ISO-8601 字符串。 */
    private val mapper: ObjectMapper = jacksonObjectMapper()
        .findAndRegisterModules()
        .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)

    @Test
    fun `eventId auto-filled with distinct valid UUIDs at construction`() {
        val before = LocalDateTime.now()
        val first = TestEvent("agg-1", TestPayload("SKU-1", 2))
        val second = TestEvent("agg-2", TestPayload("SKU-2", 3))

        // 合法 UUID（可直接被消费方 UUID.fromString 解析）
        assertThat(UUID.fromString(first.eventId)).isNotNull()
        assertThat(UUID.fromString(second.eventId)).isNotNull()
        // 每个实例独立生成，不共享
        assertThat(first.eventId).isNotEqualTo(second.eventId)
    }

    @Test
    fun `occurredAt auto-filled at construction moment`() {
        val before = LocalDateTime.now()
        val event = TestEvent("agg-1", TestPayload("SKU-1", 2))
        val after = LocalDateTime.now()

        assertThat(event.occurredAt).isAfterOrEqualTo(before)
        assertThat(event.occurredAt).isBeforeOrEqualTo(after)
    }

    @Test
    fun `subclass supplies aggregateId and payload`() {
        val payload = TestPayload("SKU-1", 2)
        val event = TestEvent("SO-001", payload)

        assertThat(event.aggregateId).isEqualTo("SO-001")
        assertThat(event.payload).isEqualTo(payload)
        // DomainEvent 继承 BaseEntity 仅为兼容既有基类，事件字段不受其影响
        assertThat(event).isInstanceOf(BaseEntity::class.java)
    }

    @Test
    fun `serializes to consumer contract shape`() {
        val event = TestEvent("SO-001", TestPayload("SKU-1", 2))

        val json = mapper.readTree(mapper.writeValueAsString(event))

        // 消费方契约：四个事件字段必须都在 JSON 里且类型正确
        assertThat(json.get("eventId").asText()).isEqualTo(event.eventId)
        assertThat(json.get("occurredAt").asText()).isNotBlank()
        assertThat(json.get("aggregateId").asText()).isEqualTo("SO-001")
        assertThat(json.get("payload").get("skuCode").asText()).isEqualTo("SKU-1")
        assertThat(json.get("payload").get("quantity").asInt()).isEqualTo(2)
    }
}
