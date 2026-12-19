package cc.miaooo.waves.test.integration

import cc.miaooo.waves.test.common.CentralInventoryDto
import cc.miaooo.waves.test.common.ChannelReconcileDto
import cc.miaooo.waves.test.common.InventoryReportRecordDto
import cc.miaooo.waves.test.common.InventoryReportStateDto
import cc.miaooo.waves.test.common.LogicalInventoryDto
import cc.miaooo.waves.test.common.LogicalInventoryFlowDto
import cc.miaooo.waves.test.common.MockPlatformStockDto
import cc.miaooo.waves.test.common.SellableInventoryQueryDto
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.TestFixture
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Duration

/**
 * 阶段 3 第 2 站渠道库存与可售上报全链路端到端验证：
 * 1. 多店铺同名 `platformSku` 刊登隔离（`waves-base` + `waves-goods`）；
 * 2. 物理仓入库 → 中央库存聚合 → 共享池比例分配（60%/40%）→ 防抖重算 → Outbox/Kafka 派发 → `waves-order-sync` 状态机落库与 Mock 平台库存对照；
 * 3. SKU 级 `EXCLUSIVE` 覆写规则实时变更驱动重算（独占 70 + 共享池 0.40 比例取整 12），验证平台水位版本号严格单调递增；
 * 4. 人工强制对账重推 `POST /api/inventory/channel/reconcile (forceReport=true)`。
 */
@Tag("integration")
class ChannelInventoryE2ETest {

    private val inventory = TestClient.forService(ServiceUrls.INVENTORY)
    private val orderSync = TestClient.forService(ServiceUrls.ORDER_SYNC)
    private val fixture = TestFixture()

    @Test
    fun `multi-shop shared allocation, SKU exclusive override, and force reconcile propagate end to end`() {
        val shopA = fixture.createShop("CHA", "AMAZON")
        val shopB = fixture.createShop("CHB", "AMAZON")
        val warehouseCode = fixture.createWarehouse("CHWH", "渠道测试仓")
        val skuCode = fixture.createSku("CHSKU")

        // 同一 platformSku 在不同店铺分别刊登并绑定到同一个内部 skuCode
        val sharedPlatformSku = "SHARED-${fixture.code("PSKU")}"
        fixture.createOnSaleGoods("A", skuCode, "AMAZON", shopA, platformSku = sharedPlatformSku)
        fixture.createOnSaleGoods("B", skuCode, "AMAZON", shopB, platformSku = sharedPlatformSku)

        inventory.put<Map<String, Any>>(
            "/api/inventory/shop-rules/$shopA",
            mapOf(
                "logicalStockMode" to "SHARED_POOL",
                "shareRatio" to BigDecimal("0.6000"),
                "sellableSource" to "LOGICAL",
                "warehouseRegions" to emptyList<String>(),
                "warehouseCodes" to listOf(warehouseCode),
                "safetyStock" to 5,
                "reportEnabled" to true,
            ),
        )
        inventory.put<Map<String, Any>>(
            "/api/inventory/shop-rules/$shopB",
            mapOf(
                "logicalStockMode" to "SHARED_POOL",
                "shareRatio" to BigDecimal("0.4000"),
                "sellableSource" to "LOGICAL",
                "warehouseRegions" to emptyList<String>(),
                "warehouseCodes" to listOf(warehouseCode),
                "safetyStock" to 2,
                "reportEnabled" to true,
            ),
        )

        // 物理入库 100 件 → 等待防抖队列、Outbox 与 Kafka 消费者全链路收敛（60-5=55, 40-2=38）
        fixture.seedStock(warehouseCode, skuCode, 100, "CH-SEED")

        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300)).untilAsserted {
            val mockStocks = orderSync.getList<MockPlatformStockDto>(
                "/api/sync/inventory-reports/mock-platform-stock?platformSku=$sharedPlatformSku",
            )
            assertThat(mockStocks).hasSize(2)
            val byShop = mockStocks.associateBy { it.shopCode }
            assertThat(byShop[shopA]?.sellableQty).isEqualTo(55)
            assertThat(byShop[shopB]?.sellableQty).isEqualTo(38)
        }

        val central = inventory.getPage<CentralInventoryDto>(
            "/api/inventory/channel/central?skuCode=$skuCode&warehouseCodes=$warehouseCode",
        )
        assertThat(central.content.single().centralAvailableQty).isEqualTo(100)

        val logical = inventory.getPage<LogicalInventoryDto>("/api/inventory/channel/logical?skuCode=$skuCode")
        val logicalByShop = logical.content.associateBy { it.shopCode }
        assertThat(logicalByShop[shopA]?.allocatedQty).isEqualTo(60)
        assertThat(logicalByShop[shopB]?.allocatedQty).isEqualTo(40)

        val flows = inventory.getPage<LogicalInventoryFlowDto>(
            "/api/inventory/channel/logical/flows?skuCode=$skuCode",
        )
        assertThat(flows.content).isNotEmpty()

        val sellable = inventory.get<SellableInventoryQueryDto>(
            "/api/inventory/channel/sellable?skuCode=$skuCode",
        )
        val snapByShop = sellable.snapshots.content.associateBy { it.shopCode }
        assertThat(snapByShop[shopA]?.sellableQty).isEqualTo(55)
        assertThat(snapByShop[shopB]?.sellableQty).isEqualTo(38)

        val stateBeforeOverrideA = orderSync.getPage<InventoryReportStateDto>(
            "/api/sync/inventory-reports/states?shopCode=$shopA&platformSku=$sharedPlatformSku",
        ).content.single()
        val versionV1 = stateBeforeOverrideA.lastAppliedVersion
        assertThat(versionV1).isGreaterThanOrEqualTo(1L)

        // SKU 级覆写：shopA 切为独占 70 件、安全库存覆写为 0；剩余 30 件按 shopB 0.40 比例向下取整分得 12 件（S=0.4<1 保留余量），扣安全库存 2 后可售 10
        inventory.put<Map<String, Any>>(
            "/api/inventory/shop-sku-rules/$shopA/$skuCode",
            mapOf(
                "modeOverride" to "EXCLUSIVE",
                "exclusiveQuota" to 70,
                "exclusivePriority" to 10,
                "safetyStockOverride" to 0,
            ),
        )

        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300)).untilAsserted {
            val mockStocks = orderSync.getList<MockPlatformStockDto>(
                "/api/sync/inventory-reports/mock-platform-stock?platformSku=$sharedPlatformSku",
            )
            val byShop = mockStocks.associateBy { it.shopCode }
            assertThat(byShop[shopA]?.sellableQty).isEqualTo(70)
            assertThat(byShop[shopB]?.sellableQty).isEqualTo(10)
            assertThat(byShop[shopA]!!.reportVersion).isGreaterThan(versionV1)
        }

        val stateAfterOverrideA = orderSync.getPage<InventoryReportStateDto>(
            "/api/sync/inventory-reports/states?shopCode=$shopA&platformSku=$sharedPlatformSku",
        ).content.single()
        val versionV2 = stateAfterOverrideA.lastAppliedVersion
        assertThat(versionV2).isGreaterThan(versionV1)

        // 人工触发强制对账重推：即使库存未变也必须递增版本号再次派发并落地回执台账
        val reconcileResp = inventory.post<ChannelReconcileDto>(
            "/api/inventory/channel/reconcile",
            mapOf("skuCode" to skuCode, "forceReport" to true),
        )
        assertThat(reconcileResp.recalculatedSkus).isEqualTo(1)
        assertThat(reconcileResp.dispatchedReports).isGreaterThanOrEqualTo(2)

        await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(300)).untilAsserted {
            val stateAfterForce = orderSync.getPage<InventoryReportStateDto>(
                "/api/sync/inventory-reports/states?shopCode=$shopA&platformSku=$sharedPlatformSku",
            ).content.single()
            assertThat(stateAfterForce.lastAppliedVersion).isGreaterThan(versionV2)

            val records = orderSync.getPage<InventoryReportRecordDto>(
                "/api/sync/inventory-reports/records?shopCode=$shopA&platformSku=$sharedPlatformSku",
            )
            assertThat(records.content.any { it.forceReport && it.status == "SUCCESS" }).isTrue()
        }
    }
}
