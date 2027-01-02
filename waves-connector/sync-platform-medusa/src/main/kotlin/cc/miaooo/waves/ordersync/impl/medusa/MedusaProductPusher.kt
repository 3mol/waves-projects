package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.PublishOptionPayload
import cc.miaooo.waves.common.event.PublishStepLog
import cc.miaooo.waves.common.event.PublishVariantPayload
import cc.miaooo.waves.ordersync.spi.ChannelCategoryOption
import cc.miaooo.waves.ordersync.spi.ChannelPublishMetadata
import cc.miaooo.waves.ordersync.spi.ChannelRegionOption
import cc.miaooo.waves.ordersync.spi.ChannelSalesChannelOption
import cc.miaooo.waves.ordersync.spi.ChannelShippingProfileOption
import cc.miaooo.waves.ordersync.spi.ChannelStockLocationOption
import cc.miaooo.waves.ordersync.spi.MultiShopAdapterPort
import cc.miaooo.waves.ordersync.spi.PlatformProductPushException
import cc.miaooo.waves.ordersync.spi.PlatformProductPusher
import cc.miaooo.waves.ordersync.spi.ProductPushReceipt
import cc.miaooo.waves.ordersync.spi.PublishedVariantMapping
import cc.miaooo.waves.ordersync.spi.PushProductCommand
import cc.miaooo.waves.ordersync.spi.UnpublishProductCommand
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Medusa v2 商品刊登与元数据探测适配器（实现 SPI #6 [PlatformProductPusher]）。
 * - 始终注册为 Bean，由运行期 [enabled] 属性控制启停（兼容 Native AOT）；
 * - 强制 `(platform, shopCode)` 双维度匹配；
 * - 更新已有商品时严格走「主信息（不含 `variants`）→ 规格维度增量同步 → `variants/batch`」，
 *   严禁在 `POST /admin/products/{id}` 中裸传全量 `variants` 以免 Medusa v2 删除旧变体。
 */
@Component
class MedusaProductPusher(
    private val props: MedusaSyncProperties,
    private val client: MedusaAdminClient,
    private val objectMapper: ObjectMapper = jacksonObjectMapper(),
    private val clock: Clock = Clock.systemUTC(),
    private val configResolver: MedusaShopConfigResolver = MedusaShopConfigResolver(props),
) : PlatformProductPusher, MultiShopAdapterPort {

    @Autowired
    constructor(
        props: MedusaSyncProperties,
        client: MedusaAdminClient,
        configResolver: MedusaShopConfigResolver,
    ) : this(
        props = props,
        client = client,
        objectMapper = jacksonObjectMapper(),
        clock = Clock.systemUTC(),
        configResolver = configResolver,
    )

    private val log = LoggerFactory.getLogger(javaClass)

    private data class CachedMetadata(
        val metadata: ChannelPublishMetadata,
        val expiresAt: Instant,
        val connectionFingerprint: String,
    )

    private val metadataCache = ConcurrentHashMap<String, CachedMetadata>()

    override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
    override val enabled: Boolean get() = configResolver.isAdapterEnabled(props.productPushEnabled)
    override val adapterName: String = "MedusaProductPusher"
    override val shopCode: String get() = props.shopCode.trim().uppercase()

    override fun activeShopCodes(): List<String> = configResolver.activeShopCodes(props.productPushEnabled)

    override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
        configResolver.supports(platform, shopCode)

    override fun isEnabledFor(platform: SalesPlatform, shopCode: String): Boolean =
        configResolver.isEnabledFor(platform, shopCode, props.productPushEnabled)

    override fun fetchPublishMetadata(shopCode: String, forceRefresh: Boolean): ChannelPublishMetadata {
        val normalizedShop = shopCode.trim().uppercase().ifEmpty { this.shopCode }
        val now = clock.instant()
        if (!isEnabledFor(platform, normalizedShop)) {
            return ChannelPublishMetadata(
                shopCode = normalizedShop,
                salesPlatform = platform,
                adapterName = adapterName,
                reachable = false,
                errorMessage = "Medusa 商品刊登适配器未启用",
                fetchedAt = now,
            )
        }
        val conn = configResolver.resolveConnection(normalizedShop)
        if (conn == null) {
            return ChannelPublishMetadata(
                shopCode = normalizedShop,
                salesPlatform = platform,
                adapterName = adapterName,
                reachable = false,
                errorMessage = "Medusa API Key 未配置",
                fetchedAt = now,
            )
        }
        val fingerprint = "${conn.baseUrl}|${conn.apiKey.hashCode()}"
        if (!forceRefresh) {
            val cached = metadataCache[normalizedShop]
            if (cached != null && cached.connectionFingerprint == fingerprint && now.isBefore(cached.expiresAt)) {
                return cached.metadata
            }
        }
        return MedusaConnectionContext.withConnection(conn.baseUrl, conn.apiKey) {
            try {
                val salesChannels = client.listSalesChannelsRaw().mapNotNull(::parseSalesChannel)
                val shippingProfiles = client.listShippingProfilesRaw().mapNotNull(::parseShippingProfile)
                val regions = client.listRegionsRaw().mapNotNull(::parseRegion)
                val stockLocations = client.listStockLocationsRaw().mapNotNull(::parseStockLocation)
                val categories = client.listProductCategoriesRaw().mapNotNull(::parseCategory)
                val supportedCurrencies = regions
                    .map { it.currencyCode.lowercase() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .ifEmpty { DEFAULT_CURRENCIES }

                val metadata = ChannelPublishMetadata(
                    shopCode = normalizedShop,
                    salesPlatform = platform,
                    adapterName = adapterName,
                    reachable = true,
                    salesChannels = salesChannels,
                    shippingProfiles = shippingProfiles,
                    regions = regions,
                    supportedCurrencies = supportedCurrencies,
                    stockLocations = stockLocations,
                    categories = categories,
                    fetchedAt = now,
                )
                val ttlSeconds = props.metadataCacheSeconds.coerceAtLeast(0L)
                if (ttlSeconds > 0L) {
                    metadataCache[normalizedShop] = CachedMetadata(metadata, now.plusSeconds(ttlSeconds), fingerprint)
                }
                metadata
            } catch (ex: Exception) {
                val translated = MedusaErrorTranslator.translate(ex, objectMapper)
                log.warn("fetch medusa publish metadata failed (shop={}): {}", normalizedShop, translated.errorSummary)
                ChannelPublishMetadata(
                    shopCode = normalizedShop,
                    salesPlatform = platform,
                    adapterName = adapterName,
                    reachable = false,
                    errorMessage = translated.errorSummary,
                    fetchedAt = now,
                )
            }
        }
    }

    override fun pushProduct(command: PushProductCommand): ProductPushReceipt {
        val stepLogs = mutableListOf<PublishStepLog>()
        val normalizedShop = command.shopCode.trim().uppercase().ifEmpty { shopCode }
        val conn = configResolver.resolveConnection(normalizedShop)
        if (conn == null) {
            val msg = "Medusa API Key 未配置"
            stepLogs.add(
                PublishStepLog(
                    step = "check_config",
                    label = "检查配置",
                    status = "FAILED",
                    detail = msg,
                ),
            )
            throw PlatformProductPushException(
                adapterName = adapterName,
                errorCode = "CONFIG_INVALID",
                errorSummary = msg,
                retryable = false,
                stepLogs = stepLogs,
            )
        }
        return MedusaConnectionContext.withConnection(conn.baseUrl, conn.apiKey) {
            pushProductWithContext(command, normalizedShop, stepLogs)
        }
    }

    private fun pushProductWithContext(
        command: PushProductCommand,
        normalizedShop: String,
        stepLogs: MutableList<PublishStepLog>,
    ): ProductPushReceipt {
        val normalizedOptions = normalizeOptions(command.options, command.variants)

        val remoteProductNode = executeStep(
            stepLogs = stepLogs,
            step = "check_existing",
            label = "查重商品",
        ) {
            val existing = findRemoteProduct(command.existingExternalProductId, command.handle)
            val detail = if (existing != null) {
                "命中已有商品 ${existing.path("id").asText("")}，将执行增量更新"
            } else {
                "未找到同名链接标识，将创建新商品"
            }
            existing to detail
        }

        val productId = if (remoteProductNode == null) {
            executeStep(
                stepLogs = stepLogs,
                step = "create_product",
                label = "创建商品",
            ) {
                val body = buildCreateProductBody(command, normalizedShop, normalizedOptions)
                val resp = client.createProduct(body)
                val createdId = extractProductId(resp)
                if (createdId.isBlank()) {
                    throw IllegalStateException("Medusa 创建商品响应缺少商品 ID")
                }
                createdId to "已创建商品 $createdId"
            }
        } else {
            val existingId = remoteProductNode.path("id").asText("").trim()
            executeStep(
                stepLogs = stepLogs,
                step = "update_product",
                label = "更新商品主信息",
            ) {
                val mainBody = buildUpdateMainProductBody(command, normalizedShop)
                client.updateProduct(existingId, mainBody)
                existingId to "已更新商品主信息 $existingId"
            }

            syncOptions(existingId, remoteProductNode, normalizedOptions, stepLogs)
            syncVariantsBatch(existingId, remoteProductNode, normalizedOptions, command.variants, command.spuCode, stepLogs)
            pruneObsoleteOptions(existingId, remoteProductNode, normalizedOptions, stepLogs)
            existingId
        }

        val (snapshotJson, snapshotNode) = executeStep(
            stepLogs = stepLogs,
            step = "fetch_snapshot",
            label = "回查库存与变体映射",
        ) {
            val raw = client.getProductRaw(productId, RestClientMedusaAdminClient.PUBLISH_PRODUCT_FIELDS)
            val node = objectMapper.readTree(raw)
            val count = node.path("variants").takeIf { it.isArray }?.size() ?: 0
            (raw to node) to "已同步 $count 个变体映射"
        }

        val defaultLocationId = resolveDefaultLocationId(snapshotNode, normalizedShop)
        val mappings = extractVariantMappings(snapshotNode, command.variants, defaultLocationId)
        val status = snapshotNode.path("status").asText(command.targetStatus).trim().lowercase()
        val updatedAt = parseInstant(snapshotNode.path("updated_at").asText(null))

        return ProductPushReceipt(
            adapterName = adapterName,
            externalProductId = productId,
            externalStatus = status,
            externalUpdatedAt = updatedAt,
            variantMappings = mappings,
            rawProductJson = snapshotJson,
            stepLogs = stepLogs,
        )
    }

    override fun unpublishProduct(command: UnpublishProductCommand): ProductPushReceipt {
        val stepLogs = mutableListOf<PublishStepLog>()
        val normalizedShop = command.shopCode.trim().uppercase().ifEmpty { shopCode }
        val conn = configResolver.resolveConnection(normalizedShop)
        if (conn == null) {
            val msg = "Medusa API Key 未配置"
            stepLogs.add(PublishStepLog("check_config", "检查配置", "FAILED", detail = msg))
            throw PlatformProductPushException(adapterName, "CONFIG_INVALID", msg, retryable = false, stepLogs = stepLogs)
        }
        return MedusaConnectionContext.withConnection(conn.baseUrl, conn.apiKey) {
            unpublishProductWithContext(command, normalizedShop, stepLogs)
        }
    }

    private fun unpublishProductWithContext(
        command: UnpublishProductCommand,
        normalizedShop: String,
        stepLogs: MutableList<PublishStepLog>,
    ): ProductPushReceipt {

        val remoteProductNode = executeStep(
            stepLogs = stepLogs,
            step = "locate_product",
            label = "定位远端商品",
        ) {
            val found = findRemoteProduct(command.externalProductId, command.handle)
            val id = found?.path("id")?.asText("")?.trim().orEmpty()
            found to if (id.isNotEmpty()) "定位到商品 $id" else "未找到远端商品"
        }

        val productId = remoteProductNode?.path("id")?.asText("")?.trim().orEmpty()
        if (productId.isEmpty()) {
            val msg = "未在 Medusa 中找到待下架商品（handle=${command.handle}）"
            stepLogs.add(PublishStepLog("unpublish_product", "下架商品", "FAILED", detail = msg))
            throw PlatformProductPushException(
                adapterName = adapterName,
                errorCode = "PRODUCT_NOT_FOUND",
                errorSummary = msg,
                retryable = false,
                stepLogs = stepLogs,
            )
        }

        executeStep(
            stepLogs = stepLogs,
            step = "unpublish_product",
            label = "下架商品",
        ) {
            client.updateProduct(productId, mapOf("status" to "draft"))
            productId to "已将商品 $productId 状态置为草稿"
        }

        val (snapshotJson, snapshotNode) = executeStep(
            stepLogs = stepLogs,
            step = "fetch_snapshot",
            label = "回查下架后状态",
        ) {
            val raw = client.getProductRaw(productId, RestClientMedusaAdminClient.PUBLISH_PRODUCT_FIELDS)
            val node = objectMapper.readTree(raw)
            (raw to node) to "当前状态：${node.path("status").asText("draft")}"
        }

        val defaultLocationId = resolveDefaultLocationId(snapshotNode, normalizedShop)
        return ProductPushReceipt(
            adapterName = adapterName,
            externalProductId = productId,
            externalStatus = snapshotNode.path("status").asText("draft").trim().lowercase(),
            externalUpdatedAt = parseInstant(snapshotNode.path("updated_at").asText(null)),
            variantMappings = extractVariantMappings(snapshotNode, emptyList(), defaultLocationId),
            rawProductJson = snapshotJson,
            stepLogs = stepLogs,
        )
    }

    private fun <T> executeStep(
        stepLogs: MutableList<PublishStepLog>,
        step: String,
        label: String,
        block: () -> Pair<T, String>,
    ): T {
        val startNanos = System.nanoTime()
        return try {
            val (result, detail) = block()
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            stepLogs.add(
                PublishStepLog(
                    step = step,
                    label = label,
                    status = "SUCCESS",
                    durationMs = elapsedMs,
                    detail = detail,
                ),
            )
            result
        } catch (ex: PlatformProductPushException) {
            throw ex
        } catch (ex: Exception) {
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            val translated = MedusaErrorTranslator.translate(ex, objectMapper)
            stepLogs.add(
                PublishStepLog(
                    step = step,
                    label = label,
                    status = "FAILED",
                    durationMs = elapsedMs,
                    httpStatus = translated.httpStatus,
                    detail = translated.errorSummary,
                    rawError = translated.rawError,
                ),
            )
            throw PlatformProductPushException(
                adapterName = adapterName,
                errorCode = translated.errorCode,
                errorSummary = translated.errorSummary,
                retryable = translated.retryable,
                stepLogs = stepLogs,
                cause = ex,
            )
        }
    }

    private fun findRemoteProduct(existingProductId: String?, handle: String): JsonNode? {
        val trimmedId = existingProductId?.trim().orEmpty()
        if (trimmedId.isNotEmpty()) {
            try {
                val raw = client.getProductRaw(trimmedId, RestClientMedusaAdminClient.PUBLISH_PRODUCT_FIELDS)
                if (raw.isNotBlank()) {
                    val node = objectMapper.readTree(raw)
                    if (node.path("id").asText("").isNotBlank()) {
                        return node
                    }
                }
            } catch (ex: HttpClientErrorException) {
                if (ex.statusCode.value() != 404) {
                    throw ex
                }
            }
        }
        val trimmedHandle = handle.trim()
        if (trimmedHandle.isEmpty()) return null
        val matchedRawList = client.findProductsByHandleRaw(trimmedHandle)
        for (raw in matchedRawList) {
            val node = runCatching { objectMapper.readTree(raw) }.getOrNull() ?: continue
            val remoteHandle = node.path("handle").asText("").trim()
            if (remoteHandle.equals(trimmedHandle, ignoreCase = true) && node.path("id").asText("").isNotBlank()) {
                return node
            }
        }
        return null
    }

    private fun normalizeOptions(
        options: List<PublishOptionPayload>,
        variants: List<PublishVariantPayload>,
    ): List<PublishOptionPayload> {
        val cleaned = LinkedHashMap<String, Pair<String, LinkedHashSet<String>>>()
        for (opt in options) {
            val title = opt.title.trim()
            if (title.isEmpty()) continue
            val lower = title.lowercase()
            val (_, values) = cleaned.getOrPut(lower) { title to LinkedHashSet() }
            opt.values.map { it.trim() }.filter { it.isNotEmpty() }.forEach { values.add(it) }
        }
        if (cleaned.isNotEmpty()) {
            for (variant in variants) {
                variant.options.forEach { (k, v) ->
                    val trimmedVal = v.trim()
                    if (trimmedVal.isEmpty()) return@forEach
                    cleaned[k.trim().lowercase()]?.second?.add(trimmedVal)
                }
            }
            val nonEmpty = cleaned.values
                .filter { it.second.isNotEmpty() }
                .map { (title, values) -> PublishOptionPayload(title, values.toList()) }
            if (nonEmpty.isNotEmpty()) return nonEmpty
        }
        val derived = linkedMapOf<String, LinkedHashSet<String>>()
        for (variant in variants) {
            variant.options.forEach { (k, v) ->
                val key = k.trim()
                val value = v.trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    derived.getOrPut(key) { LinkedHashSet() }.add(value)
                }
            }
        }
        if (derived.isNotEmpty()) {
            return derived.map { (k, v) -> PublishOptionPayload(k, v.toList()) }
        }
        return listOf(PublishOptionPayload(DEFAULT_OPTION_TITLE, listOf(DEFAULT_OPTION_VALUE)))
    }

    private fun resolveVariantOptions(
        variant: PublishVariantPayload,
        normalizedOptions: List<PublishOptionPayload>,
    ): Map<String, String> {
        if (variant.options.isNotEmpty()) {
            val mapped = linkedMapOf<String, String>()
            for (opt in normalizedOptions) {
                val value = variant.options.entries
                    .firstOrNull { it.key.trim().equals(opt.title, ignoreCase = true) }
                    ?.value?.trim()
                mapped[opt.title] = value?.takeIf { it.isNotEmpty() } ?: opt.values.first()
            }
            return mapped
        }
        return normalizedOptions.associate { it.title to it.values.first() }
    }

    private fun buildCreateProductBody(
        command: PushProductCommand,
        normalizedShop: String,
        normalizedOptions: List<PublishOptionPayload>,
    ): Map<String, Any?> {
        val body = buildUpdateMainProductBody(command, normalizedShop).toMutableMap()
        body["options"] = normalizedOptions.map { opt ->
            mapOf("title" to opt.title, "values" to opt.values)
        }
        body["variants"] = command.variants.map { variant ->
            buildVariantPayload(variant, normalizedOptions, command.spuCode, includeId = null)
        }
        return body
    }

    /**
     * 构造 `POST /admin/products/{id}` 主信息请求体：严禁包含 `variants` 与 `options`。
     */
    private fun buildUpdateMainProductBody(
        command: PushProductCommand,
        normalizedShop: String,
    ): Map<String, Any?> {
        val cfg = command.channelConfig
        val body = linkedMapOf<String, Any?>(
            "title" to command.title.trim(),
            "handle" to command.handle.trim(),
            "description" to command.description,
            "status" to command.targetStatus.trim().lowercase().ifEmpty { "published" },
            "discountable" to cfg.discountable,
            "images" to command.imageUrls
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { mapOf("url" to it) },
            "sales_channels" to cfg.salesChannelIds
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .map { mapOf("id" to it) },
            "categories" to cfg.categoryIds
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .map { mapOf("id" to it) },
            "metadata" to mapOf(
                "waves_spu_code" to command.spuCode,
                "waves_shop_code" to normalizedShop,
                "waves_listing_id" to command.listingId.toString(),
            ),
        )
        command.subtitle?.trim()?.takeIf { it.isNotEmpty() }?.let { body["subtitle"] = it }
        command.thumbnailUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { body["thumbnail"] = it }
        cfg.shippingProfileId?.trim()?.takeIf { it.isNotEmpty() }?.let { body["shipping_profile_id"] = it }
        cfg.weight?.let { body["weight"] = it }
        cfg.length?.let { body["length"] = it }
        cfg.width?.let { body["width"] = it }
        cfg.height?.let { body["height"] = it }
        cfg.originCountry?.trim()?.takeIf { it.isNotEmpty() }?.let { body["origin_country"] = it }
        cfg.hsCode?.trim()?.takeIf { it.isNotEmpty() }?.let { body["hs_code"] = it }
        cfg.material?.trim()?.takeIf { it.isNotEmpty() }?.let { body["material"] = it }
        return body
    }

    private fun buildVariantPayload(
        variant: PublishVariantPayload,
        normalizedOptions: List<PublishOptionPayload>,
        spuCode: String,
        includeId: String?,
    ): Map<String, Any?> {
        val body = linkedMapOf<String, Any?>(
            "title" to variant.variantTitle.trim().ifEmpty { variant.platformSku.trim() },
            "sku" to variant.platformSku.trim(),
            "options" to resolveVariantOptions(variant, normalizedOptions),
            "prices" to variant.prices.map { price ->
                mapOf(
                    "currency_code" to price.currencyCode.trim().lowercase(),
                    "amount" to price.amount,
                )
            },
            "manage_inventory" to true,
            "allow_backorder" to variant.allowBackorder,
            "metadata" to mapOf(
                "waves_sku_code" to variant.skuCode,
                "waves_spu_code" to spuCode,
            ),
        )
        if (!includeId.isNullOrBlank()) {
            body["id"] = includeId
        }
        variant.barcode?.trim()?.takeIf { it.isNotEmpty() }?.let { body["barcode"] = it }
        return body
    }

    private fun syncOptions(
        productId: String,
        remoteProductNode: JsonNode,
        normalizedOptions: List<PublishOptionPayload>,
        stepLogs: MutableList<PublishStepLog>,
    ) {
        val startNanos = System.nanoTime()
        try {
            val existingOptionsByTitle = linkedMapOf<String, Pair<String, LinkedHashSet<String>>>()
            val optionsNode = remoteProductNode.path("options")
            if (optionsNode.isArray) {
                for (optNode in optionsNode) {
                    val optId = optNode.path("id").asText("").trim()
                    val title = optNode.path("title").asText("").trim()
                    if (optId.isEmpty() || title.isEmpty()) continue
                    val values = LinkedHashSet<String>()
                    val valuesNode = optNode.path("values")
                    if (valuesNode.isArray) {
                        for (valNode in valuesNode) {
                            val text = if (valNode.isTextual) valNode.asText("") else valNode.path("value").asText("")
                            val trimmed = text.trim()
                            if (trimmed.isNotEmpty()) values.add(trimmed)
                        }
                    }
                    existingOptionsByTitle[title.lowercase()] = optId to values
                }
            }

            var createdCount = 0
            var updatedCount = 0
            for (desired in normalizedOptions) {
                val existing = existingOptionsByTitle[desired.title.lowercase()]
                if (existing == null) {
                    client.createProductOption(
                        productId,
                        mapOf("title" to desired.title, "values" to desired.values),
                    )
                    createdCount++
                } else {
                    val (optionId, existingValues) = existing
                    val merged = LinkedHashSet(existingValues)
                    val changed = merged.addAll(desired.values)
                    if (changed) {
                        client.updateProductOption(productId, optionId, mapOf("values" to merged.toList()))
                        updatedCount++
                    }
                }
            }

            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            if (createdCount == 0 && updatedCount == 0) {
                stepLogs.add(
                    PublishStepLog(
                        step = "sync_options",
                        label = "同步规格维度",
                        status = "SKIPPED",
                        durationMs = elapsedMs,
                        detail = "规格维度无变化",
                    ),
                )
            } else {
                stepLogs.add(
                    PublishStepLog(
                        step = "sync_options",
                        label = "同步规格维度",
                        status = "SUCCESS",
                        durationMs = elapsedMs,
                        detail = "新增 $createdCount 个维度，扩展 $updatedCount 个维度",
                    ),
                )
            }
        } catch (ex: Exception) {
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            val translated = MedusaErrorTranslator.translate(ex, objectMapper)
            stepLogs.add(
                PublishStepLog(
                    step = "sync_options",
                    label = "同步规格维度",
                    status = "FAILED",
                    durationMs = elapsedMs,
                    httpStatus = translated.httpStatus,
                    detail = translated.errorSummary,
                    rawError = translated.rawError,
                ),
            )
            throw PlatformProductPushException(
                adapterName = adapterName,
                errorCode = translated.errorCode,
                errorSummary = translated.errorSummary,
                retryable = translated.retryable,
                stepLogs = stepLogs,
                cause = ex,
            )
        }
    }

    private fun syncVariantsBatch(
        productId: String,
        remoteProductNode: JsonNode,
        normalizedOptions: List<PublishOptionPayload>,
        variants: List<PublishVariantPayload>,
        spuCode: String,
        stepLogs: MutableList<PublishStepLog>,
    ) {
        executeStep(
            stepLogs = stepLogs,
            step = "batch_variants",
            label = "增量同步变体",
        ) {
            val remoteVariantsById = mutableSetOf<String>()
            val remoteVariantIdBySku = mutableMapOf<String, String>()
            val variantsNode = remoteProductNode.path("variants")
            if (variantsNode.isArray) {
                for (v in variantsNode) {
                    val id = v.path("id").asText("").trim()
                    val sku = v.path("sku").asText("").trim()
                    if (id.isNotEmpty()) {
                        remoteVariantsById.add(id)
                        if (sku.isNotEmpty()) {
                            remoteVariantIdBySku[sku] = id
                        }
                    }
                }
            }

            val toCreate = mutableListOf<Map<String, Any?>>()
            val toUpdate = mutableListOf<Map<String, Any?>>()
            for (variant in variants) {
                val explicitId = variant.existingExternalVariantId?.trim()?.takeIf { it.isNotEmpty() }
                val matchedId = when {
                    explicitId != null && explicitId in remoteVariantsById -> explicitId
                    else -> remoteVariantIdBySku[variant.platformSku.trim()]
                }
                if (matchedId != null) {
                    toUpdate.add(buildVariantPayload(variant, normalizedOptions, spuCode, includeId = matchedId))
                } else {
                    toCreate.add(buildVariantPayload(variant, normalizedOptions, spuCode, includeId = null))
                }
            }

            val batchBody = linkedMapOf<String, Any?>()
            if (toCreate.isNotEmpty()) batchBody["create"] = toCreate
            if (toUpdate.isNotEmpty()) batchBody["update"] = toUpdate
            if (batchBody.isNotEmpty()) {
                client.batchProductVariants(productId, batchBody)
            }
            Unit to "更新 ${toUpdate.size} 个变体，新增 ${toCreate.size} 个变体"
        }
    }

    private fun pruneObsoleteOptions(
        productId: String,
        remoteProductNode: JsonNode,
        normalizedOptions: List<PublishOptionPayload>,
        stepLogs: MutableList<PublishStepLog>,
    ) {
        val optionsNode = remoteProductNode.path("options")
        if (!optionsNode.isArray || optionsNode.isEmpty) return

        val desiredTitles = normalizedOptions.map { it.title.trim().lowercase() }.toSet()
        val obsolete = mutableListOf<Pair<String, String>>()
        for (optNode in optionsNode) {
            val optId = optNode.path("id").asText("").trim()
            val title = optNode.path("title").asText("").trim()
            if (optId.isEmpty() || title.isEmpty()) continue
            if (title.lowercase() !in desiredTitles) {
                obsolete.add(optId to title)
            }
        }
        if (obsolete.isEmpty()) return

        val startNanos = System.nanoTime()
        var deletedCount = 0
        val skipped = mutableListOf<String>()
        for ((optId, title) in obsolete) {
            try {
                client.deleteProductOption(productId, optId)
                deletedCount++
            } catch (ex: HttpClientErrorException) {
                if (ex.statusCode.value() == 404) {
                    continue
                }
                val translated = MedusaErrorTranslator.translate(ex, objectMapper)
                log.warn(
                    "skip deleting obsolete medusa option (productId={}, optionId={}, title={}): {}",
                    productId,
                    optId,
                    title,
                    translated.errorSummary,
                )
                skipped.add(title)
            } catch (ex: Exception) {
                val translated = MedusaErrorTranslator.translate(ex, objectMapper)
                log.warn(
                    "skip deleting obsolete medusa option (productId={}, optionId={}, title={}): {}",
                    productId,
                    optId,
                    title,
                    translated.errorSummary,
                )
                skipped.add(title)
            }
        }

        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
        val detail = if (skipped.isEmpty()) {
            "已清理 $deletedCount 个废弃维度"
        } else {
            "已清理 $deletedCount 个废弃维度，跳过 ${skipped.size} 个仍被引用的维度（${skipped.joinToString("、")}）"
        }
        stepLogs.add(
            PublishStepLog(
                step = "prune_options",
                label = "清理废弃规格维度",
                status = if (skipped.isEmpty()) "SUCCESS" else "SKIPPED",
                durationMs = elapsedMs,
                detail = detail,
            ),
        )
    }

    private fun extractProductId(rawResponse: String): String {
        if (rawResponse.isBlank()) return ""
        val root = objectMapper.readTree(rawResponse)
        return root.path("product").path("id").asText("").trim()
            .ifEmpty { root.path("id").asText("").trim() }
    }

    private fun resolveDefaultLocationId(snapshotNode: JsonNode, normalizedShop: String): String {
        val configured = props.locationId.trim()
        if (configured.isNotEmpty()) return configured

        val variantsNode = snapshotNode.path("variants")
        if (variantsNode.isArray) {
            for (variant in variantsNode) {
                val levels = variant.path("inventory_items").firstOrNull()
                    ?.path("inventory")?.path("location_levels")
                if (levels != null && levels.isArray) {
                    val found = levels.firstOrNull()?.path("location_id")?.asText("")?.trim().orEmpty()
                    if (found.isNotEmpty()) return found
                }
            }
        }
        val cachedLoc = metadataCache[normalizedShop]?.metadata?.stockLocations?.firstOrNull()?.id.orEmpty()
        if (cachedLoc.isNotEmpty()) return cachedLoc
        return runCatching {
            client.listStockLocationsRaw(limit = 5).firstOrNull()?.let { raw ->
                objectMapper.readTree(raw).path("id").asText("").trim()
            }.orEmpty()
        }.getOrDefault("")
    }

    private fun extractVariantMappings(
        snapshotNode: JsonNode,
        requestedVariants: List<PublishVariantPayload>,
        defaultLocationId: String,
    ): List<PublishedVariantMapping> {
        val variantsNode = snapshotNode.path("variants")
        if (!variantsNode.isArray) return emptyList()
        val skuCodeByPlatformSku = requestedVariants.associate { it.platformSku.trim() to it.skuCode }
        val results = mutableListOf<PublishedVariantMapping>()
        for (variant in variantsNode) {
            val variantId = variant.path("id").asText("").trim()
            val platformSku = variant.path("sku").asText("").trim()
            if (variantId.isEmpty() || platformSku.isEmpty()) continue
            val skuCode = variant.path("metadata").path("waves_sku_code").asText("").trim()
                .ifEmpty { skuCodeByPlatformSku[platformSku] ?: platformSku }
            val variantTitle = variant.path("title").asText("").trim()
            val inventoryMetaJson = extractInventoryMetaJson(variant, defaultLocationId)
            results.add(
                PublishedVariantMapping(
                    skuCode = skuCode,
                    platformSku = platformSku,
                    externalVariantId = variantId,
                    variantTitle = variantTitle,
                    inventoryMetaJson = inventoryMetaJson,
                ),
            )
        }
        return results
    }

    private fun extractInventoryMetaJson(variantNode: JsonNode, defaultLocationId: String): String {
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
        }.ifEmpty { defaultLocationId }

        val meta = linkedMapOf<String, Any>(
            "inventory_item_id" to inventoryItemId,
            "has_location_level" to (matchedLevel != null),
        )
        if (locationId.isNotEmpty()) {
            meta["location_id"] = locationId
        }
        return objectMapper.writeValueAsString(meta)
    }

    private fun parseSalesChannel(raw: String): ChannelSalesChannelOption? {
        val node = runCatching { objectMapper.readTree(raw) }.getOrNull() ?: return null
        val id = node.path("id").asText("").trim()
        if (id.isEmpty()) return null
        return ChannelSalesChannelOption(
            id = id,
            name = node.path("name").asText(id).trim().ifEmpty { id },
            disabled = node.path("is_disabled").asBoolean(false),
        )
    }

    private fun parseShippingProfile(raw: String): ChannelShippingProfileOption? {
        val node = runCatching { objectMapper.readTree(raw) }.getOrNull() ?: return null
        val id = node.path("id").asText("").trim()
        if (id.isEmpty()) return null
        return ChannelShippingProfileOption(
            id = id,
            name = node.path("name").asText(id).trim().ifEmpty { id },
            type = node.path("type").asText(null)?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    private fun parseRegion(raw: String): ChannelRegionOption? {
        val node = runCatching { objectMapper.readTree(raw) }.getOrNull() ?: return null
        val id = node.path("id").asText("").trim()
        val currency = node.path("currency_code").asText("").trim().lowercase()
        if (id.isEmpty() || currency.isEmpty()) return null
        val countriesNode = node.path("countries")
        val countries = if (countriesNode.isArray) {
            countriesNode.mapNotNull { it.path("iso_2").asText("").trim().uppercase().takeIf { c -> c.isNotEmpty() } }
        } else {
            emptyList()
        }
        return ChannelRegionOption(
            id = id,
            name = node.path("name").asText(id).trim().ifEmpty { id },
            currencyCode = currency,
            countries = countries,
        )
    }

    private fun parseStockLocation(raw: String): ChannelStockLocationOption? {
        val node = runCatching { objectMapper.readTree(raw) }.getOrNull() ?: return null
        val id = node.path("id").asText("").trim()
        if (id.isEmpty()) return null
        return ChannelStockLocationOption(
            id = id,
            name = node.path("name").asText(id).trim().ifEmpty { id },
        )
    }

    private fun parseCategory(raw: String): ChannelCategoryOption? {
        val node = runCatching { objectMapper.readTree(raw) }.getOrNull() ?: return null
        val id = node.path("id").asText("").trim()
        if (id.isEmpty()) return null
        return ChannelCategoryOption(
            id = id,
            name = node.path("name").asText(id).trim().ifEmpty { id },
            handle = node.path("handle").asText(null)?.trim()?.takeIf { it.isNotEmpty() },
            active = node.path("is_active").asBoolean(true),
            parentCategoryId = node.path("parent_category_id").asText(null)?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    private fun parseInstant(raw: String?): Instant? =
        raw?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { Instant.parse(it) }.getOrNull() }

    companion object {
        const val DEFAULT_OPTION_TITLE = "Default"
        const val DEFAULT_OPTION_VALUE = "Default"
        private val DEFAULT_CURRENCIES = listOf("eur", "usd")
    }
}
