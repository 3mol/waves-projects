package cc.miaooo.waves.test.integration

import cc.miaooo.waves.test.common.FulfillmentOrderResponse
import cc.miaooo.waves.test.common.PackageResponse
import cc.miaooo.waves.test.common.PurchaseOrderResponse
import cc.miaooo.waves.test.common.ReceiveOrderResponse
import cc.miaooo.waves.test.common.SalesOrderResponse
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.ShipmentResponse
import cc.miaooo.waves.test.common.StatsFulfillmentDto
import cc.miaooo.waves.test.common.StatsInventoryValuationDto
import cc.miaooo.waves.test.common.StatsOverviewDto
import cc.miaooo.waves.test.common.StatsRebuildResultDto
import cc.miaooo.waves.test.common.StatsStatusDto
import cc.miaooo.waves.test.common.StatsTopSkusDto
import cc.miaooo.waves.test.common.StatsTrendsDto
import cc.miaooo.waves.test.common.TestAuth
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.TestFixture
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/**
 * 阶段 3 第 4 站经营看板与统计中心全栈端到端验证（经网关 :8080）：
 * 1. 采购入库 (10 × ¥40 = ¥400) + 销售订单发货 (4 × ¥120 = ¥480, COGS ¥160) + 运单完结 (运费 ¥130)
 *    异步投影至 waves-stats，校验 overview 毛利守恒、trends、top skus、inventory valuation、fulfillment；
 * 2. 执行 POST /api/stats/admin/rebuild 全量重放重建，校验宽表结果与增量实时投影逐项一致；
 * 3. 验证统计端点未登录 401 与 operator 调用 rebuild 403 RBAC。
 */
@Tag("integration")
class StatsDashboardE2ETest {

    private val gatewayUrl = ServiceUrls.GATEWAY
    private val anonGateway = TestClient(gatewayUrl)
    private val gateway = TestClient.forService(gatewayUrl)
    private val fixture = TestFixture.viaGateway(gateway)

    @Test
    fun `business flow populates stats overview, trends, top skus, inventory valuation, fulfillment, and rebuild preserves exact equivalence`() {
        val today = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()
        val beforeOv = gateway.get<StatsOverviewDto>("/api/stats/overview?from=$today&to=$today")
        val beforeFul = gateway.get<StatsFulfillmentDto>("/api/stats/fulfillment?from=$today&to=$today")
        val beforeStatus = gateway.get<StatsStatusDto>("/api/stats/status")

        val prefix = "StatsE2E"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse("STWH", "统计测试仓")
        val supplier = fixture.createSupplier(prefix)
        val channel = fixture.createChannel(prefix, carrier = "DHL")
        fixture.createFreightTemplate(prefix, channel, zone = "北美")
        val shopCode = fixture.createShop(prefix, "AMAZON")
        val platformSku = fixture.createOnSaleGoods(prefix, sku, salesPlatform = "AMAZON", shopCode = shopCode)

        // 1. 采购 10 件 @ ¥40.00 -> PurchaseInboundSettlementRequested (+¥400) + InventoryCostChanged
        val poCode = fixture.code("PO-ST")
        val roCode = fixture.code("RO-ST")
        gateway.post<PurchaseOrderResponse>(
            "/api/purchase-order",
            mapOf(
                "purchaseOrderCode" to poCode,
                "supplierCode" to supplier,
                "currencyCode" to "CNY",
                "exchangeRate" to BigDecimal.ONE,
                "taxIncluded" to false,
                "taxRate" to BigDecimal.ZERO,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 10, "unitPrice" to BigDecimal("40.00"))),
            ),
        )
        gateway.put<PurchaseOrderResponse>("/api/purchase-order/code/$poCode/submit")
        gateway.put<PurchaseOrderResponse>("/api/purchase-order/code/$poCode/confirm")
        gateway.put<PurchaseOrderResponse>("/api/purchase-order/code/$poCode/ship")
        gateway.post<ReceiveOrderResponse>(
            "/api/receive-order",
            mapOf(
                "receiveOrderCode" to roCode,
                "supplierCode" to supplier,
                "warehouseCode" to wh,
                "items" to listOf(mapOf("purchaseOrderCode" to poCode, "skuCode" to sku, "quantity" to 10)),
            ),
        )
        gateway.put<ReceiveOrderResponse>("/api/receive-order/code/$roCode/confirm")

        // 2. 销售订单 4 件 @ ¥120.00 -> 履约锁库 → 打包交接 -> SalesOrderReceivableRequested (+¥480) + COGS (+¥160)
        val soCode = fixture.createSalesOrder(
            prefix,
            listOf(Triple(platformSku, 4, 120)),
            salesPlatform = "AMAZON",
            shopCode = shopCode,
        )
        gateway.put<SalesOrderResponse>("/api/sales-order/code/$soCode/confirm")
        val foCode = fixture.code("FO-ST")
        gateway.post<FulfillmentOrderResponse>(
            "/api/fulfillment-order",
            mapOf(
                "fulfillmentOrderCode" to foCode,
                "salesOrderCode" to soCode,
                "warehouseCode" to wh,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 4)),
            ),
        )
        gateway.put<FulfillmentOrderResponse>("/api/fulfillment-order/code/$foCode/pick")
        val pkgCode = fixture.code("PKG-ST")
        gateway.post<PackageResponse>(
            "/api/package",
            mapOf(
                "packageCode" to pkgCode,
                "fulfillmentOrderCode" to foCode,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 4)),
            ),
        )
        gateway.put<PackageResponse>("/api/package/code/$pkgCode/pack")
        gateway.put<PackageResponse>(
            "/api/package/code/$pkgCode/handover",
            mapOf(
                "channelCode" to channel,
                "destinationCountry" to "US",
                "destinationZone" to "北美",
            ),
        )

        // 3. 显式创建带重量的运单并推进至 COMPLETED -> ShipmentFreightSettlementRequested (+¥130)
        val freightShipmentCode = fixture.code("SHP-STFR")
        gateway.post<ShipmentResponse>(
            "/api/shipment",
            mapOf(
                "shipmentCode" to freightShipmentCode,
                "packageCode" to fixture.code("PKG-STFR"),
                "channelCode" to channel,
                "destinationCountry" to "US",
                "destinationZone" to "北美",
                "weight" to BigDecimal("1.2"),
            ),
        )
        gateway.put<ShipmentResponse>("/api/shipment/code/$freightShipmentCode/print-label")
        gateway.put<ShipmentResponse>("/api/shipment/code/$freightShipmentCode/pick-up")
        gateway.post<Map<String, Any>>(
            "/api/shipment/code/$freightShipmentCode/event",
            mapOf("location" to "US", "description" to "delivered", "statusCode" to "DELIVERED"),
        )
        gateway.put<ShipmentResponse>("/api/shipment/code/$freightShipmentCode/complete")

        // 4. 等待 Kafka 微批消费收敛并逐项断言读模型口径
        await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(400)).untilAsserted {
            val inv = gateway.get<StatsInventoryValuationDto>("/api/stats/inventory-valuation?warehouseCode=$wh")
            val skuInv = inv.items.content.firstOrNull { it.skuCode == sku }
            assertThat(skuInv).isNotNull
            assertThat(skuInv!!.onHandQty).isEqualTo(6)
            assertThat(skuInv.totalCostBase).isEqualByComparingTo("240.00")

            val topSkus = gateway.get<StatsTopSkusDto>(
                "/api/stats/skus/top?from=$today&to=$today&dimension=SKU&sort=cogs&limit=100",
            )
            val skuRow = topSkus.items.firstOrNull { it.skuKey == sku }
            assertThat(skuRow).isNotNull
            assertThat(skuRow!!.salesQty).isEqualTo(4)
            assertThat(skuRow.cogsBase).isEqualByComparingTo("160.00")

            val ov = gateway.get<StatsOverviewDto>("/api/stats/overview?from=$today&to=$today")
            assertThat(ov.cogsBase).isGreaterThanOrEqualTo(beforeOv.cogsBase.add(BigDecimal("160.00")))
            assertThat(ov.purchaseInBase).isGreaterThanOrEqualTo(beforeOv.purchaseInBase.add(BigDecimal("400.00")))
            assertThat(ov.receivableBase).isGreaterThanOrEqualTo(beforeOv.receivableBase.add(BigDecimal("480.00")))
            assertThat(ov.freightBase).isGreaterThanOrEqualTo(beforeOv.freightBase.add(BigDecimal("130.00")))
            assertThat(ov.grossProfitBase)
                .isEqualByComparingTo(ov.receivableBase.subtract(ov.cogsBase).subtract(ov.freightBase))

            val trends = gateway.get<StatsTrendsDto>("/api/stats/trends?from=$today&to=$today")
            assertThat(trends.points).hasSize(1)
            assertThat(trends.points[0].grossProfitBase).isEqualByComparingTo(ov.grossProfitBase)

            val ful = gateway.get<StatsFulfillmentDto>("/api/stats/fulfillment?from=$today&to=$today")
            assertThat(ful.purchaseInBase).isGreaterThanOrEqualTo(beforeFul.purchaseInBase.add(BigDecimal("400.00")))
            assertThat(ful.netPurchaseBase).isEqualByComparingTo(ful.purchaseInBase.subtract(ful.purchaseReturnBase))

            val status = gateway.get<StatsStatusDto>("/api/stats/status")
            assertThat(status.service).isEqualTo("waves-stats")
            assertThat(status.journalCount).isGreaterThan(beforeStatus.journalCount)
        }

        // 5. 全量重放重建一致性断言（rebuild 会自动递增 Redis 缓存版本）
        val snapBeforeRebuild = gateway.get<StatsOverviewDto>("/api/stats/overview?from=$today&to=$today")
        val invBeforeRebuild = gateway.get<StatsInventoryValuationDto>("/api/stats/inventory-valuation?warehouseCode=$wh")
        val skuBeforeRebuild = gateway.get<StatsTopSkusDto>(
            "/api/stats/skus/top?from=$today&to=$today&dimension=SKU&sort=cogs&limit=100",
        )

        val rebuildResult = gateway.post<StatsRebuildResultDto>("/api/stats/admin/rebuild", emptyMap<String, Any>())
        assertThat(rebuildResult.fullRebuild).isTrue()
        assertThat(rebuildResult.replayedFacts).isGreaterThan(0)

        val snapAfterRebuild = gateway.get<StatsOverviewDto>("/api/stats/overview?from=$today&to=$today")
        assertThat(snapAfterRebuild.receivableBase).isEqualByComparingTo(snapBeforeRebuild.receivableBase)
        assertThat(snapAfterRebuild.cogsBase).isEqualByComparingTo(snapBeforeRebuild.cogsBase)
        assertThat(snapAfterRebuild.freightBase).isEqualByComparingTo(snapBeforeRebuild.freightBase)
        assertThat(snapAfterRebuild.grossProfitBase).isEqualByComparingTo(snapBeforeRebuild.grossProfitBase)
        assertThat(snapAfterRebuild.purchaseInBase).isEqualByComparingTo(snapBeforeRebuild.purchaseInBase)
        assertThat(snapAfterRebuild.inventoryTotalValueBase).isEqualByComparingTo(snapBeforeRebuild.inventoryTotalValueBase)

        val invAfterRebuild = gateway.get<StatsInventoryValuationDto>("/api/stats/inventory-valuation?warehouseCode=$wh")
        val skuInvAfter = invAfterRebuild.items.content.firstOrNull { it.skuCode == sku }
        val skuInvBefore = invBeforeRebuild.items.content.firstOrNull { it.skuCode == sku }
        assertThat(skuInvAfter?.onHandQty).isEqualTo(skuInvBefore?.onHandQty)
        assertThat(skuInvAfter?.totalCostBase).isEqualByComparingTo(skuInvBefore?.totalCostBase)

        val skuAfterRebuild = gateway.get<StatsTopSkusDto>(
            "/api/stats/skus/top?from=$today&to=$today&dimension=SKU&sort=cogs&limit=100",
        )
        val afterRow = skuAfterRebuild.items.firstOrNull { it.skuKey == sku }
        val beforeRow = skuBeforeRebuild.items.firstOrNull { it.skuKey == sku }
        assertThat(afterRow?.salesQty).isEqualTo(beforeRow?.salesQty)
        assertThat(afterRow?.cogsBase).isEqualByComparingTo(beforeRow?.cogsBase)
    }

    @Test
    fun `stats endpoints enforce authentication and ADMIN_WRITE RBAC for rebuild`() {
        assertThat(anonGateway.raw(HttpMethod.GET, "/api/stats/overview").statusCode)
            .isEqualTo(401)

        // VIEWER 仅持有 :read 权限：可查看经营看板，但无 stats:admin:write 权限执行重放重建
        val viewerToken = TestAuth.loginBearer("viewer", "Viewer@123456", gatewayUrl)
        val viewerGateway = TestClient.withBearer(gatewayUrl, viewerToken)
        assertThat(viewerGateway.raw(HttpMethod.GET, "/api/stats/overview").statusCode)
            .isEqualTo(200)
        assertThat(
            viewerGateway.raw(HttpMethod.POST, "/api/stats/admin/rebuild", emptyMap<String, Any>()).statusCode,
        ).isEqualTo(403)
    }
}
