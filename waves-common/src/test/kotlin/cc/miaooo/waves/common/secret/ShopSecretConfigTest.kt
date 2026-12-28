package cc.miaooo.waves.common.secret

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.ShopSecretConfigChanged
import cc.miaooo.waves.common.event.ShopSecretConfigChangedPayload
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class ShopSecretConfigTest {

    private val objectMapper = jacksonObjectMapper()

    @Test
    fun `secret masker masks values of varying length and merges fields safely`() {
        assertThat(SecretMasker.mask(null)).isEqualTo("")
        assertThat(SecretMasker.mask("   ")).isEqualTo("")
        assertThat(SecretMasker.mask("abcd")).isEqualTo("****")
        assertThat(SecretMasker.mask("abcdefgh")).isEqualTo("ab****gh")
        assertThat(SecretMasker.mask("sk_live_1234567890")).isEqualTo("sk_l****7890")

        val existing = "sk_live_1234567890"
        val masked = SecretMasker.mask(existing)
        assertThat(SecretMasker.mergeSecretField("", existing)).isEqualTo(existing)
        assertThat(SecretMasker.mergeSecretField("   ", existing)).isEqualTo(existing)
        assertThat(SecretMasker.mergeSecretField(masked, existing)).isEqualTo(existing)
        assertThat(SecretMasker.mergeSecretField("sk_new_9999999999", existing)).isEqualTo("sk_new_9999999999")
        assertThat(SecretMasker.mergeSecretField("ab****cd", existing)).isEqualTo("ab****cd")
        assertThat(SecretMasker.mergeSecretField("", null)).isEqualTo("")
    }

    @Test
    fun `polymorphic ShopSecretConfig round-trips all five secret types via Jackson`() {
        val cases = listOf(
            "MEDUSA" to MedusaPlatformSecret(secretApiKey = "sk_medusa_123456", baseUrl = "http://localhost:9000"),
            "AMAZON" to AmazonPlatformSecret(
                clientId = "amz-cid",
                clientSecret = "amz-secret-1234",
                refreshToken = "amz-refresh-5678",
                sellerId = "SELLER-1",
                marketplaceId = "ATVPDKIKX0DER",
            ),
            "SHOPIFY" to ShopifyPlatformSecret(
                accessToken = "shpat_123456789",
                apiSecretKey = "shpss_987654321",
                storeDomain = "demo.myshopify.com",
            ),
            "EBAY" to EbayPlatformSecret(
                appId = "ebay-app",
                certId = "ebay-cert-1234",
                devId = "ebay-dev",
                refreshToken = "ebay-refresh-5678",
            ),
            "WALMART" to WalmartPlatformSecret(
                clientId = "wm-cid",
                clientSecret = "wm-secret-1234",
            ),
        )

        for ((expectedType, secret) in cases) {
            val cfg = ShopSecretConfig(authorized = true, secret = secret)
            val json = objectMapper.writeValueAsString(cfg)
            val tree = objectMapper.readTree(json)
            assertThat(tree.path("authorized").asBoolean()).isTrue()
            assertThat(tree.path("secret").path("type").asText()).isEqualTo(expectedType)

            val decoded = objectMapper.readValue(json, ShopSecretConfig::class.java)
            assertThat(decoded).isEqualTo(cfg)
            assertThat(decoded.secret?.secretType).isEqualTo(expectedType)
        }

        val emptyJson = objectMapper.writeValueAsString(ShopSecretConfig())
        assertThat(objectMapper.readValue(emptyJson, ShopSecretConfig::class.java))
            .isEqualTo(ShopSecretConfig(authorized = false, secret = null))
    }

    @Test
    fun `masking validation merging and toString behave correctly for every secret type`() {
        val medusa = MedusaPlatformSecret(secretApiKey = "sk_medusa_123456", baseUrl = "  http://medusa:9000  ")
        assertThat(medusa.supportedPlatform).isEqualTo(SalesPlatform.INDEPENDENT)
        assertThat(medusa.validateForAuthorization()).isEmpty()
        assertThat(MedusaPlatformSecret().validateForAuthorization()).containsExactly("Secret API Key")
        assertThat(medusa.masked()).isEqualTo(MedusaPlatformSecret("sk_m****3456", "http://medusa:9000"))
        assertThat(medusa.toString()).doesNotContain("sk_medusa_123456").contains("sk_m****3456")

        // Same-type merge keeps secret when blank or masked echo; cross-type merge does not reuse old secret
        assertThat(MedusaPlatformSecret(secretApiKey = "sk_m****3456", baseUrl = "http://new:9000").mergeWithExisting(medusa))
            .isEqualTo(MedusaPlatformSecret("sk_medusa_123456", "http://new:9000"))
        assertThat(MedusaPlatformSecret(secretApiKey = "").mergeWithExisting(WalmartPlatformSecret("id", "sec")))
            .isEqualTo(MedusaPlatformSecret(secretApiKey = "", baseUrl = null))

        val amazon = AmazonPlatformSecret("cid", "amz-secret-1234", "amz-refresh-5678", " s1 ", " m1 ")
        assertThat(amazon.supportedPlatform).isEqualTo(SalesPlatform.AMAZON)
        assertThat(amazon.validateForAuthorization()).isEmpty()
        assertThat(AmazonPlatformSecret().validateForAuthorization())
            .containsExactly("Client ID", "Client Secret", "Refresh Token")
        assertThat(amazon.masked().clientSecret).isEqualTo("amz-****1234")
        assertThat(amazon.masked().refreshToken).isEqualTo("amz-****5678")
        assertThat(amazon.toString()).doesNotContain("amz-secret-1234").doesNotContain("amz-refresh-5678")
        assertThat(AmazonPlatformSecret("cid2", "", "", "s2", null).mergeWithExisting(amazon))
            .isEqualTo(AmazonPlatformSecret("cid2", "amz-secret-1234", "amz-refresh-5678", "s2", null))

        val shopify = ShopifyPlatformSecret("shpat_12345678", "shpss_87654321", " a.myshopify.com ")
        assertThat(shopify.supportedPlatform).isEqualTo(SalesPlatform.SHOPIFY)
        assertThat(shopify.validateForAuthorization()).isEmpty()
        assertThat(ShopifyPlatformSecret().validateForAuthorization())
            .containsExactly("Access Token", "API Secret Key")
        assertThat(shopify.toString()).doesNotContain("shpat_12345678").doesNotContain("shpss_87654321")
        assertThat(ShopifyPlatformSecret("", "", "b.myshopify.com").mergeWithExisting(shopify))
            .isEqualTo(ShopifyPlatformSecret("shpat_12345678", "shpss_87654321", "b.myshopify.com"))

        val ebay = EbayPlatformSecret("app1", "cert-1234567", " dev1 ", "ref-7654321")
        assertThat(ebay.supportedPlatform).isEqualTo(SalesPlatform.EBAY)
        assertThat(ebay.validateForAuthorization()).isEmpty()
        assertThat(EbayPlatformSecret().validateForAuthorization())
            .containsExactly("App ID", "Cert ID", "Refresh Token")
        assertThat(ebay.toString()).doesNotContain("cert-1234567").doesNotContain("ref-7654321")
        assertThat(EbayPlatformSecret("app2", "", null, "").mergeWithExisting(ebay))
            .isEqualTo(EbayPlatformSecret("app2", "cert-1234567", null, "ref-7654321"))

        val walmart = WalmartPlatformSecret("wm1", "wm-secret-9999")
        assertThat(walmart.supportedPlatform).isEqualTo(SalesPlatform.WALMART)
        assertThat(walmart.validateForAuthorization()).isEmpty()
        assertThat(WalmartPlatformSecret().validateForAuthorization())
            .containsExactly("Client ID", "Client Secret")
        assertThat(walmart.toString()).doesNotContain("wm-secret-9999")
        assertThat(WalmartPlatformSecret("wm2", "").mergeWithExisting(walmart))
            .isEqualTo(WalmartPlatformSecret("wm2", "wm-secret-9999"))

        val cfg = ShopSecretConfig(authorized = true, secret = medusa)
        assertThat(cfg.masked().secret).isEqualTo(medusa.masked())
    }

    @Test
    fun `ShopSecretConfigChanged event round-trips polymorphic secrets and LocalDateTime via Jackson`() {
        val mapper = jacksonObjectMapper().findAndRegisterModules()
        val changedAt = LocalDateTime.of(2026, 12, 28, 20, 30, 15)
        val events = listOf(
            ShopSecretConfigChanged(
                aggregateId = "MEDUSA",
                payload = ShopSecretConfigChangedPayload(
                    shopCode = "MEDUSA",
                    shopName = "Medusa Store",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    status = 1,
                    secretConfig = ShopSecretConfig(
                        authorized = true,
                        secret = MedusaPlatformSecret(secretApiKey = "sk_live_abc123", baseUrl = "http://localhost:9000"),
                    ),
                    changedAt = changedAt,
                ),
            ),
            ShopSecretConfigChanged(
                aggregateId = "EBAY-US",
                payload = ShopSecretConfigChangedPayload(
                    shopCode = "EBAY-US",
                    shopName = "eBay US",
                    salesPlatform = SalesPlatform.EBAY,
                    status = 1,
                    secretConfig = ShopSecretConfig(
                        authorized = false,
                        secret = EbayPlatformSecret(appId = "app-1", certId = "cert-1", devId = "dev-1", refreshToken = "ref-1"),
                    ),
                    changedAt = changedAt,
                ),
            ),
        )

        for (event in events) {
            val json = mapper.writeValueAsString(event)
            val tree = mapper.readTree(json)
            assertThat(tree.path("payload").path("secretConfig").path("secret").path("type").asText())
                .isEqualTo(event.payload.secretConfig.secret?.secretType)
            val decoded = mapper.readValue(json, ShopSecretConfigChanged::class.java)
            assertThat(decoded.aggregateId).isEqualTo(event.aggregateId)
            assertThat(decoded.payload).isEqualTo(event.payload)
        }
    }
}
