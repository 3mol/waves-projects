package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.secret.AmazonPlatformSecret
import cc.miaooo.waves.common.secret.MedusaPlatformSecret
import cc.miaooo.waves.common.secret.ShopSecretConfig
import cc.miaooo.waves.common.secret.ShopSecretSnapshot
import cc.miaooo.waves.ordersync.spi.ShopSecretConfigProvider
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("order-sync")
class MedusaShopConfigResolverTest {

    private fun providerOf(vararg snapshots: ShopSecretSnapshot): ShopSecretConfigProvider =
        object : ShopSecretConfigProvider {
            override fun listAll(): List<ShopSecretSnapshot> = snapshots.toList()
        }

    @Test
    fun `enables dynamic authorized Medusa shops even when static props disabled`() {
        val props = MedusaSyncProperties().apply {
            enabled = false
            baseUrl = "http://default-medusa:9000"
            apiKey = ""
            shopCode = "MEDUSA"
        }
        val provider = providerOf(
            ShopSecretSnapshot(
                shopCode = "MEDUSA-US",
                shopName = "Medusa US",
                salesPlatform = SalesPlatform.INDEPENDENT,
                status = 1,
                secretConfig = ShopSecretConfig(true, MedusaPlatformSecret("sk_us_123", "http://us-medusa:9000")),
            ),
            ShopSecretSnapshot(
                shopCode = "MEDUSA-EU",
                shopName = "Medusa EU",
                salesPlatform = SalesPlatform.INDEPENDENT,
                status = 1,
                secretConfig = ShopSecretConfig(true, MedusaPlatformSecret("sk_eu_456", null)),
            ),
            ShopSecretSnapshot(
                shopCode = "MEDUSA-OFF",
                shopName = "Medusa Off",
                salesPlatform = SalesPlatform.INDEPENDENT,
                status = 1,
                secretConfig = ShopSecretConfig(false, MedusaPlatformSecret("sk_off_789")),
            ),
            ShopSecretSnapshot(
                shopCode = "MEDUSA-DISABLED",
                shopName = "Medusa Disabled",
                salesPlatform = SalesPlatform.INDEPENDENT,
                status = 0,
                secretConfig = ShopSecretConfig(true, MedusaPlatformSecret("sk_dis_000")),
            ),
            ShopSecretSnapshot(
                shopCode = "AMZ-US",
                shopName = "Amazon US",
                salesPlatform = SalesPlatform.AMAZON,
                status = 1,
                secretConfig = ShopSecretConfig(true, AmazonPlatformSecret("cid", "sec", "ref")),
            ),
        )
        val resolver = MedusaShopConfigResolver(props, provider)

        assertThat(resolver.activeShopCodes()).containsExactly("MEDUSA-US", "MEDUSA-EU")
        assertThat(resolver.isAdapterEnabled()).isTrue()
        assertThat(resolver.isAdapterEnabled(featureEnabled = false)).isFalse()
        assertThat(resolver.activeShopCodes(featureEnabled = false)).isEmpty()

        // 含暂未授权店铺仍支持 supports（便于离线重放）
        assertThat(resolver.supports(SalesPlatform.INDEPENDENT, "MEDUSA-OFF")).isTrue()
        assertThat(resolver.isEnabledFor(SalesPlatform.INDEPENDENT, "MEDUSA-OFF")).isFalse()
        assertThat(resolver.isEnabledFor(SalesPlatform.INDEPENDENT, "MEDUSA-US")).isTrue()
        assertThat(resolver.supports(SalesPlatform.AMAZON, "AMZ-US")).isFalse()

        val usConn = resolver.resolveConnection("medusa-us")!!
        assertThat(usConn.baseUrl).isEqualTo("http://us-medusa:9000")
        assertThat(usConn.apiKey).isEqualTo("sk_us_123")
        assertThat(usConn.source).isEqualTo(MedusaShopConfigResolver.SOURCE_DYNAMIC)

        val euConn = resolver.resolveConnection("MEDUSA-EU")!!
        assertThat(euConn.baseUrl).isEqualTo("http://default-medusa:9000")
        assertThat(euConn.apiKey).isEqualTo("sk_eu_456")

        assertThat(resolver.resolveConnection("MEDUSA-OFF")).isNull()
        assertThat(resolver.resolveConnection("MEDUSA-DISABLED")).isNull()
        assertThat(resolver.resolveConnection("   ")).isNull()
    }

    @Test
    fun `explicitly unauthorized or disabled base record blocks static fallback`() {
        val props = MedusaSyncProperties().apply {
            enabled = true
            baseUrl = "http://static:9000"
            apiKey = "sk_static_123"
            shopCode = "MEDUSA"
        }

        // 未在 base 中配置时回落到静态配置
        val fallbackResolver = MedusaShopConfigResolver(props, providerOf())
        assertThat(fallbackResolver.activeShopCodes()).containsExactly("MEDUSA")
        assertThat(fallbackResolver.resolveConnection("MEDUSA")?.source).isEqualTo(MedusaShopConfigResolver.SOURCE_STATIC)

        // base 中存在非 Medusa 凭证的启用店铺（如 WAVESSHOP）不影响静态兜底
        val unrelatedResolver = MedusaShopConfigResolver(
            props,
            providerOf(
                ShopSecretSnapshot(
                    shopCode = "MEDUSA",
                    shopName = "Medusa",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    status = 1,
                    secretConfig = ShopSecretConfig(false, null),
                ),
            ),
        )
        assertThat(unrelatedResolver.activeShopCodes()).containsExactly("MEDUSA")
        assertThat(unrelatedResolver.resolveConnection("MEDUSA")?.apiKey).isEqualTo("sk_static_123")

        // base 中明确配置 Medusa 凭证但 authorized=false -> 不回落静态 key
        val unauthResolver = MedusaShopConfigResolver(
            props,
            providerOf(
                ShopSecretSnapshot(
                    shopCode = "MEDUSA",
                    shopName = "Medusa",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    status = 1,
                    secretConfig = ShopSecretConfig(false, MedusaPlatformSecret("sk_dyn_123")),
                ),
            ),
        )
        assertThat(unauthResolver.activeShopCodes()).isEmpty()
        assertThat(unauthResolver.isAdapterEnabled()).isFalse()
        assertThat(unauthResolver.resolveConnection("MEDUSA")).isNull()

        // base 中停用店铺 -> 不回落静态 key
        val disabledResolver = MedusaShopConfigResolver(
            props,
            providerOf(
                ShopSecretSnapshot(
                    shopCode = "MEDUSA",
                    shopName = "Medusa",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    status = 0,
                    secretConfig = ShopSecretConfig(true, MedusaPlatformSecret("sk_dyn_123")),
                ),
            ),
        )
        assertThat(disabledResolver.activeShopCodes()).isEmpty()
        assertThat(disabledResolver.resolveConnection("MEDUSA")).isNull()
    }
}
