package cc.miaooo.waves.eventing.ops

import cc.miaooo.waves.common.secret.SecretMasker
import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class EventPayloadRedactorTest {

    private val mapper = ObjectMapper()

    @Test
    fun `redacts all five platform secret types while preserving non-sensitive fields`() {
        val medusa = """
            {
              "payload": {
                "shopCode": "MEDUSA-01",
                "secretConfig": {
                  "authorized": true,
                  "secret": {
                    "type": "MEDUSA",
                    "secretApiKey": "sk_live_1234567890abcdef",
                    "baseUrl": "http://192.168.22.167:31900"
                  }
                }
              }
            }
        """.trimIndent()
        val medusaNode = mapper.readTree(EventPayloadRedactor.redact(medusa))
        assertThat(medusaNode.at("/payload/shopCode").asText()).isEqualTo("MEDUSA-01")
        assertThat(medusaNode.at("/payload/secretConfig/authorized").asBoolean()).isTrue()
        assertThat(medusaNode.at("/payload/secretConfig/secret/type").asText()).isEqualTo("MEDUSA")
        assertThat(medusaNode.at("/payload/secretConfig/secret/baseUrl").asText())
            .isEqualTo("http://192.168.22.167:31900")
        assertThat(medusaNode.at("/payload/secretConfig/secret/secretApiKey").asText())
            .isEqualTo(SecretMasker.mask("sk_live_1234567890abcdef"))

        val others = """
            {
              "amazon": {"type": "AMAZON", "clientId": "amzn-client-1", "clientSecret": "amzn-sec-987654", "refreshToken": "Atzr|refresh123456"},
              "shopify": {"type": "SHOPIFY", "accessToken": "shpat_abcdef123456", "apiSecretKey": "shpss_secret987654"},
              "ebay": {"type": "EBAY", "appId": "ebay-app-1", "certId": "ebay-cert-987654", "refreshToken": "v^1.1#ebayrefresh"},
              "walmart": {"type": "WALMART", "clientId": "wm-client-1", "clientSecret": "wm-sec-123456"},
              "extras": [{"password": "my-password-99", "secret": "raw-secret-12345", "token": "tok_abc123456", "emptySecret": ""}]
            }
        """.trimIndent()
        val redacted = EventPayloadRedactor.redact(others)
        val node = mapper.readTree(redacted)
        assertThat(node.at("/amazon/clientId").asText()).isEqualTo("amzn-client-1")
        assertThat(node.at("/amazon/clientSecret").asText()).isEqualTo(SecretMasker.mask("amzn-sec-987654"))
        assertThat(node.at("/amazon/refreshToken").asText()).isEqualTo(SecretMasker.mask("Atzr|refresh123456"))
        assertThat(node.at("/shopify/accessToken").asText()).isEqualTo(SecretMasker.mask("shpat_abcdef123456"))
        assertThat(node.at("/shopify/apiSecretKey").asText()).isEqualTo(SecretMasker.mask("shpss_secret987654"))
        assertThat(node.at("/ebay/appId").asText()).isEqualTo("ebay-app-1")
        assertThat(node.at("/ebay/certId").asText()).isEqualTo(SecretMasker.mask("ebay-cert-987654"))
        assertThat(node.at("/ebay/refreshToken").asText()).isEqualTo(SecretMasker.mask("v^1.1#ebayrefresh"))
        assertThat(node.at("/walmart/clientId").asText()).isEqualTo("wm-client-1")
        assertThat(node.at("/walmart/clientSecret").asText()).isEqualTo(SecretMasker.mask("wm-sec-123456"))
        assertThat(node.at("/extras/0/password").asText()).isEqualTo(SecretMasker.mask("my-password-99"))
        assertThat(node.at("/extras/0/secret").asText()).isEqualTo(SecretMasker.mask("raw-secret-12345"))
        assertThat(node.at("/extras/0/token").asText()).isEqualTo(SecretMasker.mask("tok_abc123456"))
        assertThat(redacted).doesNotContain("amzn-sec-987654", "shpat_abcdef123456", "ebay-cert-987654", "wm-sec-123456")
    }

    @Test
    fun `returns blank, non-json poison, blank secret values, and clean payloads untouched`() {
        assertThat(EventPayloadRedactor.redact("")).isEqualTo("")
        assertThat(EventPayloadRedactor.redact("   ")).isEqualTo("   ")
        assertThat(EventPayloadRedactor.redact("{poison-raw-bytes")).isEqualTo("{poison-raw-bytes")

        val clean = """{"eventId":"evt-1","amount":100,"secret":"   "}"""
        assertThat(EventPayloadRedactor.redact(clean)).isSameAs(clean)
    }
}
