package cc.miaooo.waves.logging

import cc.miaooo.waves.logging.config.WavesLoggingProperties
import cc.miaooo.waves.logging.support.HttpPathExclusionMatcher
import cc.miaooo.waves.logging.support.LogPayloadFormatter
import cc.miaooo.waves.logging.support.TopicExclusionMatcher
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneId

class LogPayloadFormatterAndMatcherTest {

    private val properties = WavesLoggingProperties().apply {
        maxPayloadLength = 120
    }
    private val formatter = LogPayloadFormatter(LogPayloadFormatter.fallbackObjectMapper(), properties)

    @Test
    fun `formats instant in ISO offset datetime`() {
        val instant = Instant.parse("2026-12-06T14:56:33.123Z")
        val formatted = formatter.formatTime(instant, ZoneId.of("Asia/Shanghai"))
        assertThat(formatted).isEqualTo("2026-12-06T22:56:33.123+08:00")
    }

    @Test
    fun `formats and masks query parameters`() {
        assertThat(formatter.formatParams(emptyMap())).isEqualTo("-")

        val params = linkedMapOf(
            "page" to arrayOf("1"),
            "tag" to arrayOf("a", "b\nc"),
            "empty" to emptyArray(),
            "password" to arrayOf("secret123"),
            "ACCESS_TOKEN" to arrayOf("ignored"),
            "accessToken" to arrayOf("tok-xyz"),
        )
        val formatted = formatter.formatParams(params)
        assertThat(formatted)
            .contains("page=1")
            .contains("tag=[a,b c]")
            .contains("empty=")
            .contains("password=***")
            .contains("accessToken=***")
            .doesNotContain("secret123")
            .doesNotContain("tok-xyz")
    }

    @Test
    fun `omits multipart and binary request bodies`() {
        val bytes = "abc".toByteArray(StandardCharsets.UTF_8)
        assertThat(formatter.formatHttpBody("multipart/form-data; boundary=---123", bytes, "UTF-8", false))
            .isEqualTo("<multipart omitted>")
        assertThat(formatter.formatHttpBody("application/octet-stream", bytes, "UTF-8", false))
            .isEqualTo("<binary omitted>")
        assertThat(formatter.formatHttpBody("image/png", bytes, "UTF-8", false))
            .isEqualTo("<binary omitted>")
        assertThat(formatter.formatHttpBody("application/pdf", bytes, "UTF-8", false))
            .isEqualTo("<binary omitted>")
        assertThat(
            formatter.formatHttpBody(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                bytes,
                "UTF-8",
                false,
            ),
        ).isEqualTo("<binary omitted>")
    }

    @Test
    fun `masks nested json and falls back cleanly on truncated json`() {
        val json = """
            {
              "user": "alice",
              "password": "my-secret-password",
              "nested": {
                "refreshToken": "rt-999",
                "items": [{"apiKey": "k-1", "sku": "SKU-1"}]
              },
              "nullableToken": null
            }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val wideFormatter = LogPayloadFormatter(
            LogPayloadFormatter.fallbackObjectMapper(),
            WavesLoggingProperties(),
        )
        val masked = wideFormatter.formatHttpBody("application/json", json, "UTF-8", false)
        assertThat(masked)
            .contains("\"user\":\"alice\"")
            .contains("\"password\":\"***\"")
            .contains("\"refreshToken\":\"***\"")
            .contains("\"apiKey\":\"***\"")
            .contains("\"sku\":\"SKU-1\"")
            .contains("\"nullableToken\":null")
            .doesNotContain("my-secret-password")
            .doesNotContain("rt-999")
            .doesNotContain("k-1")

        val brokenJson = """{"user":"bob","password":"rawSecret","token":12345,"note":"line1\n""".toByteArray()
        val maskedBroken = wideFormatter.formatHttpBody("application/json", brokenJson, "UTF-8", true)
        assertThat(maskedBroken)
            .contains("\"password\":\"***\"")
            .contains("\"token\":\"***\"")
            .endsWith("...(truncated)")
            .doesNotContain("rawSecret")
            .doesNotContain("12345")
    }

    @Test
    fun `masks form urlencoded body and truncates long text`() {
        val form = "username=alice&password=p%40ss&remember=true".toByteArray(StandardCharsets.UTF_8)
        assertThat(formatter.formatHttpBody("application/x-www-form-urlencoded", form, "UTF-8", false))
            .isEqualTo("username=alice&password=***&remember=true")

        val longText = ("a".repeat(200)).toByteArray(StandardCharsets.UTF_8)
        val truncated = formatter.formatHttpBody("text/plain", longText, "INVALID-CHARSET", false)
        assertThat(truncated).hasSize(120 + "...(truncated)".length).endsWith("...(truncated)")

        assertThat(formatter.formatHttpBody("application/json", ByteArray(0), "UTF-8", false)).isEqualTo("-")
        assertThat(formatter.formatHttpBody("application/json", "   ".toByteArray(), "UTF-8", false)).isEqualTo("-")
    }

    @Test
    fun `formats kafka payloads including domain objects byte arrays and non serializable fallback`() {
        val wideFormatter = LogPayloadFormatter(
            LogPayloadFormatter.fallbackObjectMapper(),
            WavesLoggingProperties(),
        )

        assertThat(wideFormatter.formatKafkaPayload(null)).isEqualTo("null")
        assertThat(wideFormatter.formatKafkaPayload("  ")).isEqualTo("")
        assertThat(wideFormatter.formatKafkaPayload("""{"orderCode":"SO-1","token":"secret"}"""))
            .isEqualTo("""{"orderCode":"SO-1","token":"***"}""")
        assertThat(wideFormatter.formatKafkaPayload("""{"secret":"top"}""".toByteArray()))
            .isEqualTo("""{"secret":"***"}""")
        assertThat(wideFormatter.formatKafkaPayload(ByteArray(0))).isEqualTo("-")

        data class SampleEvent(val eventId: String, val clientSecret: String)
        assertThat(wideFormatter.formatKafkaPayload(SampleEvent("evt-1", "shhh")))
            .isEqualTo("""{"eventId":"evt-1","clientSecret":"***"}""")

        val unserializable = object {
            @Suppress("unused")
            val broken: String
                get() = throw IllegalStateException("cannot serialize")
            override fun toString(): String = "SampleFallback\nValue"
        }
        assertThat(wideFormatter.formatKafkaPayload(unserializable)).isEqualTo("SampleFallback Value")
    }

    @Test
    fun `http path exclusion matcher handles defaults custom actuator base path and additional paths`() {
        val httpProps = WavesLoggingProperties.HttpLoggingProperties().apply {
            additionalExcludePaths = listOf("/api/internal/ping", "/healthz/**")
        }
        val matcher = HttpPathExclusionMatcher(httpProps, "/manage")

        assertThat(matcher.isExcluded("/actuator")).isTrue()
        assertThat(matcher.isExcluded("/actuator/health")).isTrue()
        assertThat(matcher.isExcluded("/actuator/prometheus?format=openmetrics")).isTrue()
        assertThat(matcher.isExcluded("/manage")).isTrue()
        assertThat(matcher.isExcluded("/manage/health")).isTrue()
        assertThat(matcher.isExcluded("/error")).isTrue()
        assertThat(matcher.isExcluded("/favicon.ico")).isTrue()
        assertThat(matcher.isExcluded("/swagger-ui/index.html")).isTrue()
        assertThat(matcher.isExcluded("/v3/api-docs/swagger-config")).isTrue()
        assertThat(matcher.isExcluded("/api/internal/ping")).isTrue()
        assertThat(matcher.isExcluded("/healthz/ready")).isTrue()

        assertThat(matcher.isExcluded("/api/sku")).isFalse()
        assertThat(matcher.isExcluded("/actuator-custom")).isFalse()
        assertThat(matcher.isExcluded("/manage-custom")).isFalse()
        assertThat(matcher.isExcluded("")).isFalse()
        assertThat(matcher.isExcluded(null)).isFalse()

        val disabledActuator = WavesLoggingProperties.HttpLoggingProperties().apply {
            excludeActuator = false
            excludePaths = emptyList()
        }
        assertThat(HttpPathExclusionMatcher(disabledActuator, "/actuator").isExcluded("/actuator/health")).isFalse()
        assertThat(HttpPathExclusionMatcher(httpProps, "/").isExcluded("/api/sku")).isFalse()

        val reqWithCtx = MockHttpServletRequest("GET", "/waves/api/sku").apply {
            contextPath = "/waves"
        }
        assertThat(HttpPathExclusionMatcher.resolveRequestPath(reqWithCtx)).isEqualTo("/api/sku")

        val reqFallback = MockHttpServletRequest().apply {
            servletPath = "/api/fallback"
        }
        assertThat(HttpPathExclusionMatcher.resolveRequestPath(reqFallback)).isEqualTo("/api/fallback")
    }

    @Test
    fun `topic exclusion matcher supports exact and wildcard patterns`() {
        val matcher = TopicExclusionMatcher(listOf("*-dlt", "internal.*", "exact-topic"))
        assertThat(matcher.isExcluded("ShipmentCompleted-dlt")).isTrue()
        assertThat(matcher.isExcluded("internal.metrics.v1")).isTrue()
        assertThat(matcher.isExcluded("exact-topic")).isTrue()
        assertThat(matcher.isExcluded("PlatformOrderReceived")).isFalse()
        assertThat(matcher.isExcluded(null)).isFalse()
        assertThat(TopicExclusionMatcher(emptyList()).isExcluded("PlatformOrderReceived")).isFalse()
    }
}
