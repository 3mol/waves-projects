package cc.miaooo.waves.common.secret

import cc.miaooo.waves.common.enum.SalesPlatform
import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo

/**
 * 店铺敏感凭证脱敏与合并工具。
 */
object SecretMasker {

    const val MASK_MARKER = "****"

    fun mask(raw: String?): String {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return ""
        return when {
            value.length <= 4 -> MASK_MARKER
            value.length <= 8 -> "${value.take(2)}$MASK_MARKER${value.takeLast(2)}"
            else -> "${value.take(4)}$MASK_MARKER${value.takeLast(4)}"
        }
    }

    /**
     * 合并客户端提交的敏感字段与数据库已有值：
     * - 提交为空串：保留原值（若原值为空则为空串）；
     * - 提交值精确等于已有值的脱敏形态 `mask(existing)`：保留原值；
     * - 否则视为新密钥，返回 trimmed 新值。
     */
    fun mergeSecretField(incoming: String, existing: String?): String {
        val trimmed = incoming.trim()
        val prev = existing?.trim().orEmpty()
        if (trimmed.isEmpty()) return prev
        if (prev.isNotEmpty() && trimmed == mask(prev)) return prev
        return trimmed
    }
}

/**
 * 店铺凭证配置：
 * - 字段 1：[authorized] 公共授权开关；
 * - 字段 2：[secret] 多态平台凭证对象（按 `type` 鉴别）。
 */
data class ShopSecretConfig(
    val authorized: Boolean = false,
    val secret: PlatformSecret? = null,
) {
    fun masked(): ShopSecretConfig = copy(secret = secret?.masked())
}

/**
 * 多态平台凭证基接口（Jackson 按 `"type"` 属性序列化与反序列化）。
 */
@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.PROPERTY,
    property = "type",
)
@JsonSubTypes(
    JsonSubTypes.Type(value = MedusaPlatformSecret::class, name = PlatformSecret.TYPE_MEDUSA),
    JsonSubTypes.Type(value = AmazonPlatformSecret::class, name = PlatformSecret.TYPE_AMAZON),
    JsonSubTypes.Type(value = ShopifyPlatformSecret::class, name = PlatformSecret.TYPE_SHOPIFY),
    JsonSubTypes.Type(value = EbayPlatformSecret::class, name = PlatformSecret.TYPE_EBAY),
    JsonSubTypes.Type(value = WalmartPlatformSecret::class, name = PlatformSecret.TYPE_WALMART),
)
sealed interface PlatformSecret {

    @get:JsonIgnore
    val secretType: String

    @get:JsonIgnore
    val supportedPlatform: SalesPlatform

    fun masked(): PlatformSecret

    /**
     * 校验开启授权（`authorized = true`）时必填项是否完整，返回缺失字段可读名称列表。
     */
    fun validateForAuthorization(): List<String>

    /**
     * 与已有凭证合并（保留未改动或脱敏回显的敏感字段；跨类型时直接用新值，不混用旧密钥）。
     */
    fun mergeWithExisting(existing: PlatformSecret?): PlatformSecret

    companion object {
        const val TYPE_MEDUSA = "MEDUSA"
        const val TYPE_AMAZON = "AMAZON"
        const val TYPE_SHOPIFY = "SHOPIFY"
        const val TYPE_EBAY = "EBAY"
        const val TYPE_WALMART = "WALMART"
    }
}

/**
 * Medusa v2 独立站凭证（仅需填写 Secret API Key，可选覆盖 Admin Base URL）。
 */
data class MedusaPlatformSecret(
    val secretApiKey: String = "",
    val baseUrl: String? = null,
) : PlatformSecret {

    @get:JsonIgnore
    override val secretType: String = PlatformSecret.TYPE_MEDUSA

    @get:JsonIgnore
    override val supportedPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    override fun masked(): MedusaPlatformSecret = MedusaPlatformSecret(
        secretApiKey = SecretMasker.mask(secretApiKey),
        baseUrl = baseUrl?.trim()?.takeIf { it.isNotEmpty() },
    )

    override fun validateForAuthorization(): List<String> {
        val missing = mutableListOf<String>()
        if (secretApiKey.trim().isEmpty()) {
            missing.add("Secret API Key")
        }
        return missing
    }

    override fun mergeWithExisting(existing: PlatformSecret?): MedusaPlatformSecret {
        val prev = existing as? MedusaPlatformSecret
        return MedusaPlatformSecret(
            secretApiKey = SecretMasker.mergeSecretField(secretApiKey, prev?.secretApiKey),
            baseUrl = baseUrl?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    override fun toString(): String =
        "MedusaPlatformSecret(secretApiKey=${SecretMasker.mask(secretApiKey)}, baseUrl=${baseUrl?.trim()?.takeIf { it.isNotEmpty() }})"
}

/**
 * Amazon SP-API 凭证。
 */
data class AmazonPlatformSecret(
    val clientId: String = "",
    val clientSecret: String = "",
    val refreshToken: String = "",
    val sellerId: String? = null,
    val marketplaceId: String? = null,
) : PlatformSecret {

    @get:JsonIgnore
    override val secretType: String = PlatformSecret.TYPE_AMAZON

    @get:JsonIgnore
    override val supportedPlatform: SalesPlatform = SalesPlatform.AMAZON

    override fun masked(): AmazonPlatformSecret = AmazonPlatformSecret(
        clientId = clientId.trim(),
        clientSecret = SecretMasker.mask(clientSecret),
        refreshToken = SecretMasker.mask(refreshToken),
        sellerId = sellerId?.trim()?.takeIf { it.isNotEmpty() },
        marketplaceId = marketplaceId?.trim()?.takeIf { it.isNotEmpty() },
    )

    override fun validateForAuthorization(): List<String> {
        val missing = mutableListOf<String>()
        if (clientId.trim().isEmpty()) missing.add("Client ID")
        if (clientSecret.trim().isEmpty()) missing.add("Client Secret")
        if (refreshToken.trim().isEmpty()) missing.add("Refresh Token")
        return missing
    }

    override fun mergeWithExisting(existing: PlatformSecret?): AmazonPlatformSecret {
        val prev = existing as? AmazonPlatformSecret
        return AmazonPlatformSecret(
            clientId = clientId.trim(),
            clientSecret = SecretMasker.mergeSecretField(clientSecret, prev?.clientSecret),
            refreshToken = SecretMasker.mergeSecretField(refreshToken, prev?.refreshToken),
            sellerId = sellerId?.trim()?.takeIf { it.isNotEmpty() },
            marketplaceId = marketplaceId?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    override fun toString(): String =
        "AmazonPlatformSecret(clientId=${clientId.trim()}, clientSecret=${SecretMasker.mask(clientSecret)}, refreshToken=${SecretMasker.mask(refreshToken)}, sellerId=${sellerId?.trim()?.takeIf { it.isNotEmpty() }}, marketplaceId=${marketplaceId?.trim()?.takeIf { it.isNotEmpty() }})"
}

/**
 * Shopify 店铺凭证。
 */
data class ShopifyPlatformSecret(
    val accessToken: String = "",
    val apiSecretKey: String = "",
    val storeDomain: String? = null,
) : PlatformSecret {

    @get:JsonIgnore
    override val secretType: String = PlatformSecret.TYPE_SHOPIFY

    @get:JsonIgnore
    override val supportedPlatform: SalesPlatform = SalesPlatform.SHOPIFY

    override fun masked(): ShopifyPlatformSecret = ShopifyPlatformSecret(
        accessToken = SecretMasker.mask(accessToken),
        apiSecretKey = SecretMasker.mask(apiSecretKey),
        storeDomain = storeDomain?.trim()?.takeIf { it.isNotEmpty() },
    )

    override fun validateForAuthorization(): List<String> {
        val missing = mutableListOf<String>()
        if (accessToken.trim().isEmpty()) missing.add("Access Token")
        if (apiSecretKey.trim().isEmpty()) missing.add("API Secret Key")
        return missing
    }

    override fun mergeWithExisting(existing: PlatformSecret?): ShopifyPlatformSecret {
        val prev = existing as? ShopifyPlatformSecret
        return ShopifyPlatformSecret(
            accessToken = SecretMasker.mergeSecretField(accessToken, prev?.accessToken),
            apiSecretKey = SecretMasker.mergeSecretField(apiSecretKey, prev?.apiSecretKey),
            storeDomain = storeDomain?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    override fun toString(): String =
        "ShopifyPlatformSecret(accessToken=${SecretMasker.mask(accessToken)}, apiSecretKey=${SecretMasker.mask(apiSecretKey)}, storeDomain=${storeDomain?.trim()?.takeIf { it.isNotEmpty() }})"
}

/**
 * eBay 开发者与店铺授权凭证。
 */
data class EbayPlatformSecret(
    val appId: String = "",
    val certId: String = "",
    val devId: String? = null,
    val refreshToken: String = "",
) : PlatformSecret {

    @get:JsonIgnore
    override val secretType: String = PlatformSecret.TYPE_EBAY

    @get:JsonIgnore
    override val supportedPlatform: SalesPlatform = SalesPlatform.EBAY

    override fun masked(): EbayPlatformSecret = EbayPlatformSecret(
        appId = appId.trim(),
        certId = SecretMasker.mask(certId),
        devId = devId?.trim()?.takeIf { it.isNotEmpty() },
        refreshToken = SecretMasker.mask(refreshToken),
    )

    override fun validateForAuthorization(): List<String> {
        val missing = mutableListOf<String>()
        if (appId.trim().isEmpty()) missing.add("App ID")
        if (certId.trim().isEmpty()) missing.add("Cert ID")
        if (refreshToken.trim().isEmpty()) missing.add("Refresh Token")
        return missing
    }

    override fun mergeWithExisting(existing: PlatformSecret?): EbayPlatformSecret {
        val prev = existing as? EbayPlatformSecret
        return EbayPlatformSecret(
            appId = appId.trim(),
            certId = SecretMasker.mergeSecretField(certId, prev?.certId),
            devId = devId?.trim()?.takeIf { it.isNotEmpty() },
            refreshToken = SecretMasker.mergeSecretField(refreshToken, prev?.refreshToken),
        )
    }

    override fun toString(): String =
        "EbayPlatformSecret(appId=${appId.trim()}, certId=${SecretMasker.mask(certId)}, devId=${devId?.trim()?.takeIf { it.isNotEmpty() }}, refreshToken=${SecretMasker.mask(refreshToken)})"
}

/**
 * Walmart Marketplace 凭证。
 */
data class WalmartPlatformSecret(
    val clientId: String = "",
    val clientSecret: String = "",
) : PlatformSecret {

    @get:JsonIgnore
    override val secretType: String = PlatformSecret.TYPE_WALMART

    @get:JsonIgnore
    override val supportedPlatform: SalesPlatform = SalesPlatform.WALMART

    override fun masked(): WalmartPlatformSecret = WalmartPlatformSecret(
        clientId = clientId.trim(),
        clientSecret = SecretMasker.mask(clientSecret),
    )

    override fun validateForAuthorization(): List<String> {
        val missing = mutableListOf<String>()
        if (clientId.trim().isEmpty()) missing.add("Client ID")
        if (clientSecret.trim().isEmpty()) missing.add("Client Secret")
        return missing
    }

    override fun mergeWithExisting(existing: PlatformSecret?): WalmartPlatformSecret {
        val prev = existing as? WalmartPlatformSecret
        return WalmartPlatformSecret(
            clientId = clientId.trim(),
            clientSecret = SecretMasker.mergeSecretField(clientSecret, prev?.clientSecret),
        )
    }

    override fun toString(): String =
        "WalmartPlatformSecret(clientId=${clientId.trim()}, clientSecret=${SecretMasker.mask(clientSecret)})"
}

/**
 * 内部服务间传输的店铺凭证快照（包含明文密钥，仅限受 `X-Waves-Internal-Token` 保护的内部接口返回）。
 */
data class ShopSecretSnapshot(
    val shopCode: String,
    val shopName: String,
    val salesPlatform: SalesPlatform,
    val status: Int,
    val secretConfig: ShopSecretConfig = ShopSecretConfig(),
)
