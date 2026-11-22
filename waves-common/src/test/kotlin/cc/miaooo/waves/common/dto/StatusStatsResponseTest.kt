package cc.miaooo.waves.common.dto

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.full.memberProperties

/**
 * StatusStatsResponse 契约单测：锁定前端 StatusStatsSchema（.strict()）的 JSON 形状。
 */
class StatusStatsResponseTest {

    @Test
    fun `field contract is exactly total, byStatus and extra`() {
        assertThat(StatusStatsResponse::class.memberProperties.map { it.name })
            .containsExactlyInAnyOrder("total", "byStatus", "extra")
    }

    @Test
    fun `defaults extra to empty map and serializes cleanly`() {
        val mapper = jacksonObjectMapper()
        val stats = StatusStatsResponse(
            total = 5L,
            byStatus = mapOf("PROCESSING" to 2L, "CONFIRMED" to 3L),
        )

        assertThat(stats.extra).isEmpty()

        val node = mapper.readTree(mapper.writeValueAsString(stats))
        assertThat(node["total"].asLong()).isEqualTo(5L)
        assertThat(node["byStatus"]["PROCESSING"].asLong()).isEqualTo(2L)
        assertThat(node["extra"].isObject).isTrue()
        assertThat(node["extra"].size()).isEqualTo(0)
    }
}
