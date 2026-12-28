package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.ExternalProduct
import cc.miaooo.waves.ordersync.spi.MultiShopProductPuller
import cc.miaooo.waves.ordersync.spi.ProductPullBatch
import cc.miaooo.waves.ordersync.spi.RawExternalProduct
import cc.miaooo.waves.ordersync.spi.SyncCursor
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant

/**
 * Medusa v2 商品拉取器（实现 [PlatformProductPuller]）。
 * - 拉取时展开 `*variants.inventory_items` 获取 `inventory_item_id` 与 `location_id`，
 *   一并写入 `externalInventoryMetaJson` 供库存上报热路径单次 POST 直推。
 * - 始终注册为 Bean，由运行期 [enabled] 属性控制调度启停（兼容 Native AOT）。
 */
@Component
class MedusaProductPuller(
    private val props: MedusaSyncProperties,
    private val client: MedusaAdminClient,
    private val objectMapper: ObjectMapper = jacksonObjectMapper(),
    private val configResolver: MedusaShopConfigResolver = MedusaShopConfigResolver(props),
) : MultiShopProductPuller {

    @Autowired
    constructor(
        props: MedusaSyncProperties,
        client: MedusaAdminClient,
        configResolver: MedusaShopConfigResolver,
    ) : this(props, client, jacksonObjectMapper(), configResolver)

    private val log = LoggerFactory.getLogger(javaClass)

    override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
    override val enabled: Boolean get() = configResolver.isAdapterEnabled(props.productSyncEnabled)
    override val adapterName: String = "MedusaProductPuller"
    override val shopCode: String get() = props.shopCode.trim().uppercase()
    override val adapterKey: String get() = adapterKeyFor(shopCode)
    override val mapperVersion: Int = 1

    override fun activeShopCodes(): List<String> = configResolver.activeShopCodes(props.productSyncEnabled)

    override fun adapterKeyFor(shopCode: String): String = "medusa:products:${shopCode.trim().uppercase()}"

    override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
        configResolver.supports(platform, shopCode)

    override fun isEnabledFor(platform: SalesPlatform, shopCode: String): Boolean =
        configResolver.isEnabledFor(platform, shopCode, props.productSyncEnabled)

    override fun pullProducts(cursor: SyncCursor?, limit: Int): ProductPullBatch =
        pullProducts(this.shopCode, cursor, limit)

    override fun pullProducts(shopCode: String, cursor: SyncCursor?, limit: Int): ProductPullBatch {
        val conn = configResolver.resolveConnection(shopCode)
        if (conn == null) {
            log.warn("medusa product sync skipped because no active apiKey configured for shop={}", shopCode)
            return ProductPullBatch(emptyList(), cursor, hasMore = false)
        }
        val querySince = cursor?.timestamp?.minusSeconds(props.lookbackSeconds.coerceAtLeast(0L))
        val pageSize = limit.coerceAtLeast(1)
        val maxPages = props.maxPagesPerTick.coerceAtLeast(1)

        val fetchedById = LinkedHashMap<String, RawExternalProduct>()
        var hasMore = false
        MedusaConnectionContext.withConnection(conn.baseUrl, conn.apiKey) {
            for (pageIdx in 0 until maxPages) {
                val offset = pageIdx * pageSize
                val rawList = try {
                    client.listProductsRaw(querySince, pageSize, offset)
                } catch (ex: Exception) {
                    log.warn(
                        "fetch medusa products failed (shop={}, offset={}, since={}): {}",
                        conn.shopCode, offset, querySince, ex.message,
                    )
                    return@withConnection ProductPullBatch(emptyList(), cursor, hasMore = false)
                }
                for (raw in rawList) {
                    val parsed = parseRawProduct(raw) ?: continue
                    fetchedById.putIfAbsent(parsed.externalProductId, parsed)
                }
                if (rawList.size < pageSize) {
                    hasMore = false
                    break
                }
                hasMore = pageIdx == maxPages - 1
            }
            null
        }?.let { return it }

        val documents = fetchedById.values.toList()
        val maxCursor = computeMaxCursor(cursor, documents)
        return ProductPullBatch(documents = documents, nextCursor = maxCursor, hasMore = hasMore)
    }

    override fun pullProductsBySkus(skus: Set<String>): List<RawExternalProduct> =
        pullProductsBySkus(this.shopCode, skus)

    override fun pullProductsBySkus(shopCode: String, skus: Set<String>): List<RawExternalProduct> {
        if (skus.isEmpty()) return emptyList()
        val conn = configResolver.resolveConnection(shopCode) ?: return emptyList()
        return MedusaConnectionContext.withConnection(conn.baseUrl, conn.apiKey) {
            try {
                client.listProductsBySkusRaw(skus).mapNotNull(::parseRawProduct)
            } catch (ex: Exception) {
                log.warn(
                    "on-demand fetch medusa products by skus failed (shop={}, skus={}): {}",
                    conn.shopCode, skus, ex.message,
                )
                emptyList()
            }
        }
    }

    override fun mapDocument(shopCode: String, rawPayloadJson: String): List<ExternalProduct> {
        val normalizedShop = shopCode.trim().uppercase()
        val root = objectMapper.readTree(rawPayloadJson)
        val productId = root.path("id").asText("").trim()
        if (productId.isEmpty()) return emptyList()

        val title = root.path("title").asText(productId).trim().ifEmpty { productId }
        val status = root.path("status").asText("draft").trim().lowercase()
        val updatedAt = parseInstant(root.path("updated_at").asText(null))
        val variants = root.path("variants")
        if (!variants.isArray) return emptyList()

        val results = mutableListOf<ExternalProduct>()
        for (variant in variants) {
            val sku = variant.path("sku").asText("").trim()
            if (sku.isEmpty()) continue
            val variantId = variant.path("id").asText(sku).trim().ifEmpty { sku }
            val variantTitle = variant.path("title").asText(null)?.trim()?.takeIf { it.isNotEmpty() }
            val (currencyCode, listPrice) = extractPrice(variant.path("prices"))
            val inventoryMetaJson = extractInventoryMetaJson(variant)
            results.add(
                ExternalProduct(
                    shopCode = normalizedShop,
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    externalProductId = productId,
                    externalVariantId = variantId,
                    platformSku = sku,
                    title = title,
                    variantTitle = variantTitle,
                    status = status,
                    currencyCode = currencyCode,
                    listPrice = listPrice,
                    externalInventoryMetaJson = inventoryMetaJson,
                    updatedAt = updatedAt,
                ),
            )
        }
        return results
    }

    private fun parseRawProduct(rawJson: String): RawExternalProduct? {
        val node = runCatching { objectMapper.readTree(rawJson) }.getOrNull() ?: return null
        val productId = node.path("id").asText("").trim()
        if (productId.isEmpty()) return null
        val updatedAt = parseInstant(node.path("updated_at").asText(null))
        val statusHint = node.path("status").asText(null)?.trim()?.takeIf { it.isNotEmpty() }
        val variants = node.path("variants")
        val skuHints = if (variants.isArray) {
            variants.mapNotNull { it.path("sku").asText("").trim().takeIf { s -> s.isNotEmpty() } }
        } else {
            emptyList()
        }
        return RawExternalProduct(
            externalProductId = productId,
            externalUpdatedAt = updatedAt,
            rawPayloadJson = rawJson,
            statusHint = statusHint,
            skuHints = skuHints,
        )
    }

    private fun extractPrice(pricesNode: JsonNode): Pair<String?, BigDecimal?> {
        if (!pricesNode.isArray || pricesNode.isEmpty) return null to null
        val first = pricesNode.first()
        val currency = first.path("currency_code").asText(null)?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val amountNode = first.path("amount")
        val amount = if (amountNode.isNumber) {
            amountNode.decimalValue().setScale(2, RoundingMode.HALF_UP)
        } else {
            amountNode.asText(null)?.trim()?.takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()?.setScale(2, RoundingMode.HALF_UP)
        }
        return currency to amount
    }

    private fun extractInventoryMetaJson(variantNode: JsonNode): String {
        val items = variantNode.path("inventory_items")
        if (!items.isArray || items.isEmpty) return "{}"
        val first = items.first()
        val inventoryItemId = first.path("inventory_item_id").asText("").trim()
            .ifEmpty { first.path("inventory").path("id").asText("").trim() }
        if (inventoryItemId.isEmpty()) return "{}"

        val levels = first.path("inventory").path("location_levels")
        val configuredLocation = props.locationId.trim()
        val matchedLevel = if (levels.isArray) {
            if (configuredLocation.isNotEmpty()) {
                levels.firstOrNull { it.path("location_id").asText("").trim() == configuredLocation }
            } else {
                levels.firstOrNull()
            }
        } else {
            null
        }
        val locationId = configuredLocation.ifEmpty {
            matchedLevel?.path("location_id")?.asText("")?.trim().orEmpty()
        }
        val meta = linkedMapOf<String, Any>(
            "inventory_item_id" to inventoryItemId,
            "has_location_level" to (matchedLevel != null),
        )
        if (locationId.isNotEmpty()) {
            meta["location_id"] = locationId
        }
        return objectMapper.writeValueAsString(meta)
    }

    private fun computeMaxCursor(existing: SyncCursor?, docs: List<RawExternalProduct>): SyncCursor? {
        var bestTs = existing?.timestamp
        var bestId = existing?.lastId
        for (doc in docs) {
            val ts = doc.externalUpdatedAt ?: continue
            if (bestTs == null || ts > bestTs || (ts == bestTs && doc.externalProductId > (bestId ?: ""))) {
                bestTs = ts
                bestId = doc.externalProductId
            }
        }
        return if (bestTs != null) SyncCursor(timestamp = bestTs, lastId = bestId) else existing
    }

    private fun parseInstant(raw: String?): Instant? =
        raw?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { Instant.parse(it) }.getOrNull() }
}
