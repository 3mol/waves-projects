package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.InventoryPushReceipt
import cc.miaooo.waves.ordersync.spi.MultiShopAdapterPort
import cc.miaooo.waves.ordersync.spi.PlatformInventoryPusher
import cc.miaooo.waves.ordersync.spi.PlatformPermanentException
import cc.miaooo.waves.ordersync.spi.PushInventoryCommand
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component

/**
 * Medusa v2 可售库存上报适配器（实现 [PlatformInventoryPusher]）。
 *
 * - **热路径（`DIRECT_STOCKED` 且本地元数据齐全）**：直接基于本地 `external_product_sku_index.inventory_sync_meta`
 *   发起单次 HTTP POST，零额外 GET。
 * - **冷路径自愈**：本地元数据缺失、策略为 `ALIGN_AVAILABLE` 或热路径返回 `404` 时，回源查询
 *   `inventory_items` / `stock-locations` 并返回 `refreshedInventoryMetaJson` 供上层回写索引。
 * - 始终注册为 Bean，由运行期 [enabled] 控制（兼容 GraalVM Native AOT）。
 */
@Component
class MedusaInventoryPusher(
    private val props: MedusaSyncProperties,
    private val client: MedusaAdminClient,
    private val objectMapper: ObjectMapper = jacksonObjectMapper(),
    private val configResolver: MedusaShopConfigResolver = MedusaShopConfigResolver(props),
) : PlatformInventoryPusher, MultiShopAdapterPort {

    @Autowired
    constructor(
        props: MedusaSyncProperties,
        client: MedusaAdminClient,
        configResolver: MedusaShopConfigResolver,
    ) : this(props, client, jacksonObjectMapper(), configResolver)

    private val log = LoggerFactory.getLogger(javaClass)

    override val platform: SalesPlatform = SalesPlatform.INDEPENDENT

    override val enabled: Boolean
        get() = configResolver.isAdapterEnabled(props.inventoryPushEnabled)

    override val adapterName: String = "MedusaInventoryPusher"

    override val shopCode: String
        get() = props.shopCode.trim().uppercase()

    override fun activeShopCodes(): List<String> = configResolver.activeShopCodes(props.inventoryPushEnabled)

    override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
        configResolver.supports(platform, shopCode)

    override fun isEnabledFor(platform: SalesPlatform, shopCode: String): Boolean =
        configResolver.isEnabledFor(platform, shopCode, props.inventoryPushEnabled)

    override fun pushInventory(command: PushInventoryCommand): InventoryPushReceipt {
        val conn = configResolver.resolveConnection(command.shopCode)
            ?: throw PlatformPermanentException(
                adapterName = adapterName,
                errorCode = "MEDUSA_API_KEY_BLANK",
                message = "Medusa apiKey 未配置或店铺未授权，无法上报库存: shop=${command.shopCode}",
            )
        return MedusaConnectionContext.withConnection(conn.baseUrl, conn.apiKey) {
            val baseQty = command.sellableQty.coerceAtLeast(0)
            val meta = parseLocalMeta(command.externalInventoryMetaJson)

            // 热路径：DIRECT_STOCKED 且本地元数据包含 inventory_item_id + location_id
            if (props.inventoryMode == MedusaInventoryMode.DIRECT_STOCKED && meta.isComplete()) {
                try {
                    if (meta.hasLocationLevel) {
                        callMedusa("更新库存位置水平") {
                            client.updateInventoryLocationLevel(meta.inventoryItemId, meta.locationId, baseQty)
                        }
                        return@withConnection InventoryPushReceipt(
                            adapterName = adapterName,
                            externalRequestId = "MEDUSA-INV-${meta.inventoryItemId}-${meta.locationId}-v${command.reportVersion}",
                            message = "Medusa 热路径已更新 stocked_quantity=$baseQty（v${command.reportVersion}）",
                            refreshedInventoryMetaJson = null,
                        )
                    } else {
                        callMedusa("创建库存位置水平") {
                            client.createInventoryLocationLevel(meta.inventoryItemId, meta.locationId, baseQty)
                        }
                        return@withConnection InventoryPushReceipt(
                            adapterName = adapterName,
                            externalRequestId = "MEDUSA-INV-${meta.inventoryItemId}-${meta.locationId}-v${command.reportVersion}",
                            message = "Medusa 热路径已创建 location_level stocked_quantity=$baseQty（v${command.reportVersion}）",
                            refreshedInventoryMetaJson = buildMetaJson(meta.inventoryItemId, meta.locationId, hasLevel = true),
                        )
                    }
                } catch (ex: PlatformPermanentException) {
                    if (ex.errorCode == "HTTP_404") {
                        log.warn(
                            "Medusa 热路径库存上报返回 404，触发冷路径回源自愈: sku={}, itemId={}, locId={}",
                            command.platformSku,
                            meta.inventoryItemId,
                            meta.locationId,
                        )
                    } else {
                        throw ex
                    }
                }
            }

            // 冷路径自愈：回源查询 inventory_items & stock-locations 并回写索引
            pushViaColdPath(command, baseQty)
        }
    }

    private fun pushViaColdPath(command: PushInventoryCommand, baseQty: Int): InventoryPushReceipt {
        val targetSku = command.platformSku.trim()
        val rawItems = callMedusa("查询库存条目") { client.listInventoryItemsBySkuRaw(targetSku) }
        val matchedItem = rawItems
            .mapNotNull { runCatching { objectMapper.readTree(it) }.getOrNull() }
            .firstOrNull { it.path("sku").asText("").trim() == targetSku }
            ?: throw PlatformPermanentException(
                adapterName = adapterName,
                errorCode = "MEDUSA_SKU_NOT_FOUND",
                message = "Medusa 未找到对应库存 SKU: $targetSku",
            )

        val itemId = matchedItem.path("id").asText("").trim()
        if (itemId.isEmpty()) {
            throw PlatformPermanentException(
                adapterName = adapterName,
                errorCode = "MEDUSA_SKU_NOT_FOUND",
                message = "Medusa 库存条目缺少 id: $targetSku",
            )
        }

        val levels = matchedItem.path("location_levels")
        val locationId = resolveLocationId(levels)
        val matchedLevel = if (levels.isArray) {
            levels.firstOrNull { it.path("location_id").asText("").trim() == locationId }
        } else {
            null
        }
        val hasLevel = matchedLevel != null
        val reservedQty = matchedLevel?.path("reserved_quantity")?.asInt(0)?.coerceAtLeast(0) ?: 0
        val targetQty = if (props.inventoryMode == MedusaInventoryMode.ALIGN_AVAILABLE) {
            baseQty + reservedQty
        } else {
            baseQty
        }

        if (hasLevel) {
            callMedusa("冷路径更新库存位置水平") {
                client.updateInventoryLocationLevel(itemId, locationId, targetQty)
            }
        } else {
            callMedusa("冷路径创建库存位置水平") {
                client.createInventoryLocationLevel(itemId, locationId, targetQty)
            }
        }

        val refreshedMeta = buildMetaJson(itemId, locationId, hasLevel = true)
        return InventoryPushReceipt(
            adapterName = adapterName,
            externalRequestId = "MEDUSA-INV-$itemId-$locationId-v${command.reportVersion}",
            message = "Medusa 冷路径自愈已同步 stocked_quantity=$targetQty（mode=${props.inventoryMode}, reserved=$reservedQty, v${command.reportVersion}）",
            refreshedInventoryMetaJson = refreshedMeta,
        )
    }

    private fun resolveLocationId(levels: JsonNode): String {
        val configured = props.locationId.trim()
        if (configured.isNotEmpty()) return configured

        if (levels.isArray) {
            val fromLevel = levels.firstOrNull()
                ?.path("location_id")
                ?.asText("")
                ?.trim()
                .orEmpty()
            if (fromLevel.isNotEmpty()) return fromLevel
        }

        val locations = callMedusa("查询 Stock Locations") { client.listStockLocationsRaw() }
        val fromApi = locations
            .mapNotNull { runCatching { objectMapper.readTree(it) }.getOrNull() }
            .firstOrNull()
            ?.path("id")
            ?.asText("")
            ?.trim()
            .orEmpty()
        if (fromApi.isNotEmpty()) return fromApi

        throw PlatformPermanentException(
            adapterName = adapterName,
            errorCode = "MEDUSA_LOCATION_NOT_FOUND",
            message = "Medusa 未找到可用 Stock Location",
        )
    }

    private fun parseLocalMeta(json: String?): LocalInventoryMeta {
        val fallbackLocation = props.locationId.trim()
        if (json.isNullOrBlank()) {
            return LocalInventoryMeta("", fallbackLocation, hasLocationLevel = true)
        }
        val node = runCatching { objectMapper.readTree(json) }.getOrNull()
            ?: return LocalInventoryMeta("", fallbackLocation, hasLocationLevel = true)
        val itemId = node.path("inventory_item_id").asText("").trim()
        val locId = node.path("location_id").asText("").trim().ifEmpty { fallbackLocation }
        val hasLevel = if (node.has("has_location_level") && node.path("has_location_level").isBoolean) {
            node.path("has_location_level").asBoolean()
        } else {
            true
        }
        return LocalInventoryMeta(itemId, locId, hasLevel)
    }

    private fun buildMetaJson(inventoryItemId: String, locationId: String, hasLevel: Boolean): String =
        objectMapper.writeValueAsString(
            linkedMapOf(
                "inventory_item_id" to inventoryItemId,
                "location_id" to locationId,
                "has_location_level" to hasLevel,
            ),
        )

    private inline fun <T> callMedusa(action: String, block: () -> T): T =
        cc.miaooo.waves.ordersync.impl.medusa.callMedusa(adapterName, action, block)

    private data class LocalInventoryMeta(
        val inventoryItemId: String,
        val locationId: String,
        val hasLocationLevel: Boolean,
    ) {
        fun isComplete(): Boolean = inventoryItemId.isNotBlank() && locationId.isNotBlank()
    }
}
