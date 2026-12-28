package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.secret.MedusaPlatformSecret
import cc.miaooo.waves.ordersync.spi.EmptyShopSecretConfigProvider
import cc.miaooo.waves.ordersync.spi.ShopSecretConfigProvider
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component

/**
 * Medusa 多店铺动态凭据解析器：
 * - 优先使用 `waves-base` 中配置了 `MedusaPlatformSecret` 且开启 `authorized=true` 的启用店铺；
 * - 若某店铺在 `waves-base` 中显式停用（`status != 1`）或配置了 `MedusaPlatformSecret` 但关闭了授权（`authorized=false`），
 *   则明确禁用，不回落到静态环境变量 `waves.sync.medusa.api-key`；
 * - 其余情况下若静态配置 `waves.sync.medusa.enabled=true` 且 `shopCode` 匹配，则兼容回落到静态配置。
 */
@Component
class MedusaShopConfigResolver(
    private val props: MedusaSyncProperties,
    private val secretProvider: ShopSecretConfigProvider = EmptyShopSecretConfigProvider,
) {

    @Autowired
    constructor(
        props: MedusaSyncProperties,
        secretProviderProvider: ObjectProvider<ShopSecretConfigProvider>,
    ) : this(props, secretProviderProvider.getIfAvailable { EmptyShopSecretConfigProvider })

    data class ResolvedMedusaConnection(
        val shopCode: String,
        val baseUrl: String,
        val apiKey: String,
        val source: String,
    )

    fun listDynamicAuthorized(): List<ResolvedMedusaConnection> =
        secretProvider.listAll().mapNotNull { snap ->
            val secret = snap.secretConfig.secret
            if (snap.status == 1 &&
                snap.salesPlatform == SalesPlatform.INDEPENDENT &&
                snap.secretConfig.authorized &&
                secret is MedusaPlatformSecret &&
                secret.secretApiKey.trim().isNotEmpty()
            ) {
                ResolvedMedusaConnection(
                    shopCode = snap.shopCode.trim().uppercase(),
                    baseUrl = resolveBaseUrl(secret.baseUrl),
                    apiKey = secret.secretApiKey.trim(),
                    source = SOURCE_DYNAMIC,
                )
            } else {
                null
            }
        }

    fun isExplicitlyDisabledInBase(shopCode: String): Boolean {
        val snap = secretProvider.findByShopCode(shopCode) ?: return false
        return snap.status != 1 || (snap.secretConfig.secret is MedusaPlatformSecret && !snap.secretConfig.authorized)
    }

    fun knownDynamicShopCodes(): Set<String> =
        secretProvider.listAll()
            .filter { it.salesPlatform == SalesPlatform.INDEPENDENT && it.secretConfig.secret is MedusaPlatformSecret }
            .map { it.shopCode.trim().uppercase() }
            .toSet()

    fun activeShopCodes(featureEnabled: Boolean = true): List<String> {
        if (!featureEnabled) return emptyList()
        val result = LinkedHashSet<String>()
        listDynamicAuthorized().forEach { result.add(it.shopCode) }
        val staticShop = props.shopCode.trim().uppercase()
        if (props.enabled && staticShop.isNotEmpty() && !isExplicitlyDisabledInBase(staticShop)) {
            result.add(staticShop)
        }
        return result.toList()
    }

    fun isAdapterEnabled(featureEnabled: Boolean = true): Boolean =
        featureEnabled && activeShopCodes(true).isNotEmpty()

    fun supports(platform: SalesPlatform, shopCode: String): Boolean {
        if (platform != SalesPlatform.INDEPENDENT) return false
        val normalized = shopCode.trim().uppercase()
        if (normalized.isEmpty()) return false
        return normalized in knownDynamicShopCodes() || normalized == props.shopCode.trim().uppercase()
    }

    fun isEnabledFor(platform: SalesPlatform, shopCode: String, featureEnabled: Boolean = true): Boolean {
        if (platform != SalesPlatform.INDEPENDENT || !featureEnabled) return false
        val normalized = shopCode.trim().uppercase()
        if (normalized.isEmpty()) return false
        return normalized in activeShopCodes(true)
    }

    fun resolveConnection(shopCode: String): ResolvedMedusaConnection? {
        val normalized = shopCode.trim().uppercase()
        if (normalized.isEmpty()) return null
        val snap = secretProvider.findByShopCode(normalized)
        if (snap != null) {
            if (snap.status != 1) return null
            val secret = snap.secretConfig.secret
            if (secret is MedusaPlatformSecret) {
                return if (snap.secretConfig.authorized && secret.secretApiKey.trim().isNotEmpty()) {
                    ResolvedMedusaConnection(
                        shopCode = normalized,
                        baseUrl = resolveBaseUrl(secret.baseUrl),
                        apiKey = secret.secretApiKey.trim(),
                        source = SOURCE_DYNAMIC,
                    )
                } else {
                    null
                }
            }
        }
        val staticShop = props.shopCode.trim().uppercase()
        return if (props.enabled && normalized == staticShop && props.apiKey.trim().isNotEmpty()) {
            ResolvedMedusaConnection(
                shopCode = normalized,
                baseUrl = props.baseUrl.trim(),
                apiKey = props.apiKey.trim(),
                source = SOURCE_STATIC,
            )
        } else {
            null
        }
    }

    private fun resolveBaseUrl(overrideUrl: String?): String =
        overrideUrl?.trim()?.takeIf { it.isNotEmpty() } ?: props.baseUrl.trim()

    companion object {
        const val SOURCE_DYNAMIC = "DYNAMIC_BASE"
        const val SOURCE_STATIC = "STATIC_PROPS"
    }
}
