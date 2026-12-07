package cc.miaooo.waves.test.integration

import cc.miaooo.waves.test.common.FulfillmentOrderResponse
import cc.miaooo.waves.test.common.InventoryResponse
import cc.miaooo.waves.test.common.LogisticsChannelResponse
import cc.miaooo.waves.test.common.PackageResponse
import cc.miaooo.waves.test.common.PurchaseOrderResponse
import cc.miaooo.waves.test.common.ReceiveOrderResponse
import cc.miaooo.waves.test.common.SalesOrderResponse
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.ShipmentResponse
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.TestFixture
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * 全栈经网关 Happy Path 冒烟与集成回归（#61，替代原 scripts/happy-path.sh）：
 * 全程经 gateway（:8080）跑通：
 * 准备基础数据（分类/仓库/供应商/SPU/SKU/渠道/平台Goods上架）
 * → 采购建单/提交/确认/发运 → 收货确认（库存 0 → 100/0）
 * → 销售订单（platformSku 解析 productSku）→ 履约锁库与拣货（100/0 → 90/10）
 * → 包裹打包与交接物流（90/10 → 90/0 + 自动生成运单落库）。
 */
@Tag("smoke")
@Tag("integration")
class GatewayHappyPathE2ETest {

    private val gateway = TestClient.forService(ServiceUrls.GATEWAY)
    private val fixture = TestFixture.viaGateway(gateway)

    @Test
    fun `full happy path through gateway verifies inventory transitions, productSku resolution, and shipment`() {
        val prefix = "GwHappy"

        // 1. 基础数据
        val categoryCode = fixture.code("CAT-$prefix")
        val wh = fixture.code("WH-$prefix")
        val supplier = fixture.code("SUP-$prefix")
        val spuCode = fixture.code("SPU-$prefix")
        val sku = fixture.code("SKU-$prefix")
        val channel = fixture.code("CH-$prefix")

        gateway.post<Map<String, Any>>("/api/category", mapOf("code" to categoryCode, "name" to "手机"))
        gateway.post<Map<String, Any>>(
            "/api/warehouse",
            mapOf("code" to wh, "name" to "北京仓-$prefix", "address" to "北京市朝阳区", "type" to "SELF_OWNED")
        )
        gateway.post<Map<String, Any>>(
            "/api/supplier",
            mapOf(
                "code" to supplier,
                "name" to "华为供应商-$prefix",
                "contactName" to "张三",
                "contactPhone" to "13800000000",
                "address" to "深圳市",
            )
        )
        gateway.post<Map<String, Any>>(
            "/api/spu",
            mapOf("spuCode" to spuCode, "name" to "测试手机-$prefix", "categoryCode" to categoryCode, "brand" to "HUAWEI")
        )
        gateway.post<Map<String, Any>>(
            "/api/sku/single",
            mapOf(
                "spuCode" to spuCode,
                "skuCode" to sku,
                "name" to "P60 Pro 256G 黑色",
                "price" to BigDecimal("99.99"),
                "attributes" to emptyList<Any>(),
            )
        )
        gateway.post<LogisticsChannelResponse>(
            "/api/logistics-channel",
            mapOf(
                "code" to channel,
                "name" to "顺丰国际-$prefix",
                "carrier" to "SF",
                "type" to "INTERNATIONAL_EXPRESS",
                "enabled" to true,
            )
        )
        val shopCode = fixture.createShop(prefix, "AMAZON")
        val platformSku = fixture.createOnSaleGoods(prefix, sku, salesPlatform = "AMAZON", shopCode = shopCode)

        // 2. 采购单：建单 → 提交 → 确认 → 发货
        val po = fixture.code("PO-$prefix")
        gateway.post<PurchaseOrderResponse>(
            "/api/purchase-order",
            mapOf(
                "purchaseOrderCode" to po,
                "supplierCode" to supplier,
                "items" to listOf(
                    mapOf("skuCode" to sku, "quantity" to 100, "unitPrice" to BigDecimal("25.50"))
                )
            )
        )
        assertThat(gateway.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/submit").status)
            .isEqualTo("SUBMITTED")
        assertThat(gateway.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/confirm").status)
            .isEqualTo("CONFIRMED")
        assertThat(gateway.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/ship").status)
            .isEqualTo("SHIPPED")

        // 3. 收货单：建单 → 确认（触发库存 +100）
        val ro = fixture.code("RO-$prefix")
        gateway.post<ReceiveOrderResponse>(
            "/api/receive-order",
            mapOf(
                "receiveOrderCode" to ro,
                "supplierCode" to supplier,
                "warehouseCode" to wh,
                "items" to listOf(mapOf("purchaseOrderCode" to po, "skuCode" to sku, "quantity" to 100))
            )
        )
        assertThat(gateway.put<ReceiveOrderResponse>("/api/receive-order/code/$ro/confirm").status)
            .isEqualTo("CONFIRMED")

        val invAfterInbound = gateway.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(invAfterInbound.availableQty).isEqualTo(100)
        assertThat(invAfterInbound.lockedQty).isEqualTo(0)

        // 4. 销售订单：用 platformSku 建单 → 确认 → 校验 productSku 解析
        val so = fixture.createSalesOrder(
            prefix,
            listOf(Triple(platformSku, 10, 100)),
            salesPlatform = "AMAZON",
            shopCode = shopCode,
        )
        assertThat(gateway.put<SalesOrderResponse>("/api/sales-order/code/$so/confirm").status)
            .isEqualTo("CONFIRMED")

        val soDetail = gateway.get<SalesOrderResponse>("/api/sales-order/code/$so")
        assertThat(soDetail.items).hasSize(1)
        assertThat(soDetail.items[0].platformSku).isEqualTo(platformSku)
        assertThat(soDetail.items[0].productSku).isEqualTo(sku)
        assertThat(soDetail.items[0].quantity).isEqualTo(10)

        // 5. 履约单：建单（自动锁 10）→ 拣货
        val fo = fixture.code("FO-$prefix")
        gateway.post<FulfillmentOrderResponse>(
            "/api/fulfillment-order",
            mapOf(
                "fulfillmentOrderCode" to fo,
                "salesOrderCode" to so,
                "warehouseCode" to wh,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 10))
            )
        )
        assertThat(gateway.put<FulfillmentOrderResponse>("/api/fulfillment-order/code/$fo/pick").status)
            .isEqualTo("PICKING")

        val invAfterLock = gateway.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(invAfterLock.availableQty).isEqualTo(90)
        assertThat(invAfterLock.lockedQty).isEqualTo(10)

        // 6. 包裹：建单 → 打包 → 交接（自动建运单 + 确认出库扣减 locked）
        val pkg = fixture.code("PKG-$prefix")
        gateway.post<PackageResponse>(
            "/api/package",
            mapOf(
                "packageCode" to pkg,
                "fulfillmentOrderCode" to fo,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 10))
            )
        )
        assertThat(gateway.put<PackageResponse>("/api/package/code/$pkg/pack").status)
            .isEqualTo("PACKED")
        val handedOver = gateway.put<PackageResponse>(
            "/api/package/code/$pkg/handover",
            mapOf(
                "channelCode" to channel,
                "destinationCountry" to "CN",
                "destinationZone" to "CN-110000",
            )
        )
        assertThat(handedOver.status).isEqualTo("HANDED_OVER")
        val shipmentCode = requireNotNull(handedOver.shipmentCode)
        assertThat(shipmentCode).isNotBlank()

        val invAfterHandover = gateway.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(invAfterHandover.availableQty).isEqualTo(90)
        assertThat(invAfterHandover.lockedQty).isEqualTo(0)

        // 7. 验证运单落库
        val byPackage = gateway.getList<ShipmentResponse>("/api/shipment/by-package/$pkg")
        assertThat(byPackage).hasSize(1)
        assertThat(byPackage[0].shipmentCode).isEqualTo(shipmentCode)
        assertThat(byPackage[0].packageCode).isEqualTo(pkg)
        assertThat(byPackage[0].channelCode).isEqualTo(channel)
        assertThat(byPackage[0].trackingNo).isNotBlank()

        val shipmentByCode = gateway.get<ShipmentResponse>("/api/shipment/code/$shipmentCode")
        assertThat(shipmentByCode.packageCode).isEqualTo(pkg)

        val shipmentPage = gateway.getPage<ShipmentResponse>("/api/shipment?page=0&size=20")
        assertThat(shipmentPage.total).isGreaterThanOrEqualTo(1L)
    }
}
