package cc.miaooo.waves.test.smoke

import cc.miaooo.waves.test.common.CategoryResponse
import cc.miaooo.waves.test.common.FulfillmentOrderResponse
import cc.miaooo.waves.test.common.GoodsResponse
import cc.miaooo.waves.test.common.InboundOrderResponse
import cc.miaooo.waves.test.common.InventoryResponse
import cc.miaooo.waves.test.common.InventoryTransactionResponse
import cc.miaooo.waves.test.common.OutboundOrderResponse
import cc.miaooo.waves.test.common.PersistenceSeedCodes
import cc.miaooo.waves.test.common.SalesOrderResponse
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.SkuResponse
import cc.miaooo.waves.test.common.SmokeConfig
import cc.miaooo.waves.test.common.SmokePhase
import cc.miaooo.waves.test.common.SpuResponse
import cc.miaooo.waves.test.common.TestClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * 持久化与容器重启复读冒烟校验（#62）：
 * 全程经网关 `:8080` 驱动 `waves-goods`、`waves-inventory`、`waves-order`：
 * - `-Dsmoke.phase=seed -Dsmoke.seed.code=<id>`：写入商品、仓库、入库单、销售订单与履约单（锁库 20）并立即校验。
 * - 容器重启后执行 `-Dsmoke.phase=verify -Dsmoke.seed.code=<id>`：只读复查单据与库存数据未丢失。
 * - 默认 `-Dsmoke.phase=all`（或省略）：单次运行完成写入与校验（支持单独跑 `db-smoke`）。
 */
@Tag("db-smoke")
class PersistenceVerifySmokeTest {

    private val gateway = TestClient.forService(ServiceUrls.GATEWAY)

    @Test
    fun `documents and inventory persist across service restarts`() {
        val plan = SmokeConfig.resolvePersistencePlan()
        when (plan.phase) {
            SmokePhase.SEED -> {
                seed(plan.codes)
                verify(plan.codes)
            }
            SmokePhase.VERIFY -> verify(plan.codes)
            SmokePhase.ALL -> {
                seed(plan.codes)
                verify(plan.codes)
            }
        }
    }

    private fun seed(codes: PersistenceSeedCodes) {
        val shopCode = "SHOP-${codes.seed}".uppercase()
        gateway.post<Map<String, Any>>(
            "/api/base/shops",
            mapOf(
                "shopCode" to shopCode,
                "shopName" to "持久化冒烟店铺-${codes.seed}",
                "salesPlatform" to "AMAZON",
            ),
        )
        // 1. waves-goods: 分类 → SPU → 单品 SKU → 平台商品关联上架
        gateway.post<Map<String, Any>>(
            "/api/category",
            mapOf("code" to codes.categoryCode, "name" to "持久化冒烟分类-${codes.seed}")
        )
        gateway.post<Map<String, Any>>(
            "/api/spu",
            mapOf(
                "spuCode" to codes.spuCode,
                "name" to "持久化冒烟SPU-${codes.seed}",
                "categoryCode" to codes.categoryCode,
                "brand" to "SmokeBrand",
            )
        )
        gateway.post<Map<String, Any>>(
            "/api/sku/single",
            mapOf(
                "spuCode" to codes.spuCode,
                "skuCode" to codes.skuCode,
                "name" to "持久化冒烟SKU-${codes.seed}",
                "price" to BigDecimal("88.50"),
                "attributes" to emptyList<Any>(),
            )
        )
        val createdGoods = gateway.post<GoodsResponse>(
            "/api/goods",
            mapOf(
                "shopCode" to shopCode,
                "platformSku" to codes.platformSku,
                "salesId" to codes.salesId,
                "name" to "持久化冒烟商品-${codes.seed}",
                "salesPlatform" to "AMAZON",
            )
        )
        val goodsId = requireNotNull(createdGoods.id) {
            "GoodsResponse.id must not be null for ${codes.platformSku}"
        }
        gateway.put<GoodsResponse>(
            "/api/goods/$goodsId/link-sku",
            mapOf("relatedSkuCode" to codes.skuCode)
        )
        gateway.put<GoodsResponse>(
            "/api/goods/$goodsId/status",
            mapOf("salesStatus" to "ON_SALE")
        )

        // 2. waves-inventory: 仓库 → 手工入库单 → 确认（availableQty=100）
        gateway.post<Map<String, Any>>(
            "/api/warehouse",
            mapOf(
                "code" to codes.warehouseCode,
                "name" to "持久化冒烟仓-${codes.seed}",
                "address" to "上海市浦东新区",
                "type" to "SELF_OWNED",
            )
        )
        gateway.post<InboundOrderResponse>(
            "/api/inbound-order",
            mapOf(
                "inboundOrderCode" to codes.inboundOrderCode,
                "warehouseCode" to codes.warehouseCode,
                "sourceType" to "MANUAL",
                "sourceCode" to codes.inboundSourceCode,
                "items" to listOf(mapOf("skuCode" to codes.skuCode, "quantity" to 100)),
            )
        )
        val confirmedInbound = gateway.put<InboundOrderResponse>(
            "/api/inbound-order/code/${codes.inboundOrderCode}/confirm"
        )
        assertThat(confirmedInbound.status).isEqualTo("CONFIRMED")

        // 3. waves-order + waves-inventory: 销售订单确认 → 履约单锁库 20（80/20）
        gateway.post<SalesOrderResponse>(
            "/api/sales-order",
            mapOf(
                "salesOrderCode" to codes.salesOrderCode,
                "platformOrderNo" to codes.platformOrderNo,
                "shopCode" to shopCode,
                "salesPlatform" to "AMAZON",
                "items" to listOf(
                    mapOf(
                        "platformSku" to codes.platformSku,
                        "quantity" to 20,
                        "unitPrice" to BigDecimal("88.50"),
                    )
                ),
            )
        )
        val confirmedOrder = gateway.put<SalesOrderResponse>(
            "/api/sales-order/code/${codes.salesOrderCode}/confirm"
        )
        assertThat(confirmedOrder.status).isEqualTo("CONFIRMED")

        gateway.post<FulfillmentOrderResponse>(
            "/api/fulfillment-order",
            mapOf(
                "fulfillmentOrderCode" to codes.fulfillmentOrderCode,
                "salesOrderCode" to codes.salesOrderCode,
                "warehouseCode" to codes.warehouseCode,
                "items" to listOf(mapOf("skuCode" to codes.skuCode, "quantity" to 20)),
            )
        )
    }

    private fun verify(codes: PersistenceSeedCodes) {
        // 1. waves-goods
        val category = gateway.get<CategoryResponse>("/api/category/code/${codes.categoryCode}")
        assertThat(category.code).isEqualTo(codes.categoryCode)

        val spu = gateway.get<SpuResponse>("/api/spu/code/${codes.spuCode}")
        assertThat(spu.spuCode).isEqualTo(codes.spuCode)
        assertThat(spu.categoryCode).isEqualTo(codes.categoryCode)

        val sku = gateway.get<SkuResponse>("/api/sku/code/${codes.skuCode}")
        assertThat(sku.skuCode).isEqualTo(codes.skuCode)
        assertThat(sku.spuCode).isEqualTo(codes.spuCode)
        assertThat(sku.price).isEqualByComparingTo(BigDecimal("88.50"))

        val expectedShopCode = "SHOP-${codes.seed}".uppercase()
        val goods = gateway.get<GoodsResponse>("/api/goods/by-platform-sku/${codes.platformSku}")
        assertThat(goods.shopCode).isEqualTo(expectedShopCode)
        assertThat(goods.platformSku).isEqualTo(codes.platformSku)
        assertThat(goods.relatedSkuCode).isEqualTo(codes.skuCode)
        assertThat(goods.salesStatus).isEqualTo("ON_SALE")
        assertThat(goods.salesPlatform).isEqualTo("AMAZON")

        // 2. waves-inventory
        val warehouse = gateway.get<Map<String, Any>>("/api/warehouse/code/${codes.warehouseCode}")
        assertThat(warehouse["code"]).isEqualTo(codes.warehouseCode)

        val inbound = gateway.get<InboundOrderResponse>("/api/inbound-order/code/${codes.inboundOrderCode}")
        assertThat(inbound.inboundOrderCode).isEqualTo(codes.inboundOrderCode)
        assertThat(inbound.status).isEqualTo("CONFIRMED")

        val inv = gateway.get<InventoryResponse>("/api/inventory/${codes.warehouseCode}/${codes.skuCode}")
        assertThat(inv.availableQty).isEqualTo(80)
        assertThat(inv.lockedQty).isEqualTo(20)
        assertThat(inv.inTransitQty).isEqualTo(0)
        assertThat(inv.unavailableQty).isEqualTo(0)

        val txs = gateway.getPage<InventoryTransactionResponse>(
            "/api/inventory/transaction?warehouseCode=${codes.warehouseCode}&skuCode=${codes.skuCode}&page=0&size=20"
        )
        assertThat(txs.total).isGreaterThanOrEqualTo(2L)

        // 3. waves-order + 关联出库单
        val salesOrder = gateway.get<SalesOrderResponse>("/api/sales-order/code/${codes.salesOrderCode}")
        assertThat(salesOrder.salesOrderCode).isEqualTo(codes.salesOrderCode)
        assertThat(salesOrder.shopCode).isEqualTo(expectedShopCode)
        assertThat(salesOrder.status).isEqualTo("FULFILLING")
        assertThat(salesOrder.items).hasSize(1)
        assertThat(salesOrder.items[0].platformSku).isEqualTo(codes.platformSku)
        assertThat(salesOrder.items[0].productSku).isEqualTo(codes.skuCode)
        assertThat(salesOrder.items[0].quantity).isEqualTo(20)

        val fulfillment = gateway.get<FulfillmentOrderResponse>(
            "/api/fulfillment-order/code/${codes.fulfillmentOrderCode}"
        )
        assertThat(fulfillment.fulfillmentOrderCode).isEqualTo(codes.fulfillmentOrderCode)
        assertThat(fulfillment.salesOrderCode).isEqualTo(codes.salesOrderCode)
        assertThat(fulfillment.warehouseCode).isEqualTo(codes.warehouseCode)
        assertThat(fulfillment.status).isEqualTo("PENDING")
        val outboundOrderCode = requireNotNull(fulfillment.outboundOrderCode)
        assertThat(outboundOrderCode).startsWith("OB-")

        val outbound = gateway.get<OutboundOrderResponse>("/api/outbound-order/code/$outboundOrderCode")
        assertThat(outbound.outboundOrderCode).isEqualTo(outboundOrderCode)
        assertThat(outbound.status).isEqualTo("PROCESSING")
        assertThat(outbound.sourceType).isEqualTo("SALES_ORDER")
    }
}
