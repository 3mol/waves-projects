package cc.miaooo.waves.test.integration

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.test.common.ImportQuotaBatchResultResponse
import cc.miaooo.waves.test.common.InventoryResponse
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.TestFixture
import cc.miaooo.waves.test.common.TransferOrderResponse
import cc.miaooo.waves.test.common.assertErrorCode
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.Duration

/**
 * 调拨链路 E2E（#44 履约路径）：计划 → 调拨单确认 → 履约创建/下发/装箱/交运 → 分箱签收 → 调拨单 COMPLETED。
 */
@Tag("integration")
class TransferE2ETest {

    private val inventory = TestClient.forService(ServiceUrls.INVENTORY)
    private val logistics = TestClient.forService(ServiceUrls.LOGISTICS)
    private val transfer = TestClient.forService(ServiceUrls.TRANSFER)
    private val fixture = TestFixture()

    @Test
    fun `happy path - full cycle drives stock from source to target via fulfillment`() {
        val prefix = "TrHappy"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A", "源仓")
        val whTo = fixture.createWarehouse("${prefix}B", "目标仓")
        val channel = fixture.createChannel(prefix, carrier = "DHL")
        fixture.seedStock(whFrom, sku, 10, prefix)
        val to = fixture.createTransfer(prefix, whFrom, whTo, items = listOf(sku to 10))

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/confirm")
        val tf = fixture.createFulfillment(prefix, listOf(to))
        val boxes = fixture.packFulfillment(tf, listOf(Triple(prefix, listOf(sku to 10), to)))
        val shipmentCode = fixture.dispatch(tf, boxes, channel)
        awaitTransferStatus(to, "IN_TRANSIT")

        moveMpsToCompleted(shipmentCode, boxes)
        awaitTransferStatus(to, "COMPLETED")

        // 源仓：available=0、locked=0；目标仓：available=10、inTransit=0（库存域异步消费 ShipmentCompleted）
        val srcInv = inventory.get<InventoryResponse>("/api/inventory/$whFrom/$sku")
        assertThat(srcInv.availableQty).isEqualTo(0)
        assertThat(srcInv.lockedQty).isEqualTo(0)
        awaitUntil("目标仓库存签收入账") {
            val dstInv = inventory.get<InventoryResponse>("/api/inventory/$whTo/$sku")
            dstInv.availableQty == 10 && dstInv.inTransitQty == 0
        }
    }

    @Test
    fun `multi-box partial dispatch - first batch keeps DISPATCHING then IN_TRANSIT`() {
        val prefix = "TrMulti"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A")
        val whTo = fixture.createWarehouse("${prefix}B")
        val channel = fixture.createChannel(prefix, carrier = "DHL")
        fixture.seedStock(whFrom, sku, 10, prefix)
        val to = fixture.createTransfer(prefix, whFrom, whTo, items = listOf(sku to 10))

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/confirm")
        val tf = fixture.createFulfillment(prefix, listOf(to))
        val boxes = fixture.packFulfillment(
            tf,
            listOf(
                Triple("${prefix}1", listOf(sku to 4), to),
                Triple("${prefix}2", listOf(sku to 6), to),
            ),
        )

        // 第一批交运 1 箱 → DISPATCHING（事件驱动异步推进，等待生效）
        fixture.dispatch(tf, listOf(boxes[0]), channel)
        awaitTransferStatus(to, "DISPATCHING")

        // 第二批交运剩余 → IN_TRANSIT、dispatched=10
        fixture.dispatch(tf, listOf(boxes[1]), channel)
        awaitTransferStatus(to, "IN_TRANSIT")
        val after = transfer.get<TransferOrderResponse>("/api/transfer-order/code/$to")
        assertThat(after.items[0].dispatchedQuantity).isEqualTo(10)
    }

    @Test
    fun `cross-transfer merge fulfillment - two transfers one fulfillment`() {
        val prefix = "TrMerge"
        val sku1 = fixture.createSku("${prefix}1")
        val sku2 = fixture.createSku("${prefix}2")
        val whFrom = fixture.createWarehouse("${prefix}A")
        val whTo = fixture.createWarehouse("${prefix}B")
        val channel = fixture.createChannel(prefix, carrier = "DHL")
        fixture.seedStock(whFrom, sku1, 5, prefix)
        fixture.seedStock(whFrom, sku2, 5, prefix)
        val to1 = fixture.createTransfer("${prefix}1", whFrom, whTo, items = listOf(sku1 to 5))
        val to2 = fixture.createTransfer("${prefix}2", whFrom, whTo, items = listOf(sku2 to 5))

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to1/confirm")
        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to2/confirm")
        // 两张调拨单合并进同一履约（同目的仓）
        val tf = fixture.createFulfillment(prefix, listOf(to1, to2))
        // 混箱：一箱同时装两个单的货（packForOrderCode 提示 TO-1，溢出部分 FIFO 归 TO-2 的 SKU）
        val boxes = fixture.packFulfillment(
            tf,
            listOf(
                Triple("${prefix}1", listOf(sku1 to 5), to1),
                Triple("${prefix}2", listOf(sku2 to 5), to2),
            ),
        )
        val shipmentCode = fixture.dispatch(tf, boxes, channel)
        val mps = logistics.get<Map<String, Any>>("/api/multi-package-shipment/code/$shipmentCode")
        @Suppress("UNCHECKED_CAST")
        val mpsBoxes = mps["boxes"] as List<Map<String, Any>>
        assertThat(mpsBoxes.map { it["boxCode"] as String }).containsExactlyInAnyOrder(*boxes.toTypedArray())

        awaitTransferStatus(to1, "IN_TRANSIT")
        awaitTransferStatus(to2, "IN_TRANSIT")
        moveMpsToCompleted(shipmentCode, boxes)
        awaitTransferStatus(to1, "COMPLETED")
        awaitTransferStatus(to2, "COMPLETED")
    }

    @Test
    fun `plan quota constraint - confirm over quota rejected with 5025`() {
        val prefix = "TrQuota"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A")
        val whTo = fixture.createWarehouse("${prefix}B")
        fixture.seedStock(whFrom, sku, 100, prefix)
        // 计划额度只给 5，调拨单要 10
        val planCode = fixture.code("TP-${prefix}Q")
        val impCode = fixture.code("IMP-${prefix}Q")
        val to = fixture.code("TO-${prefix}Q")
        transfer.post<Map<String, Any>>("/api/transfer-plan", mapOf("transferPlanCode" to planCode))
        transfer.post<Map<String, Any>>(
            "/api/transfer-plan/code/$planCode/quota-batches",
            mapOf(
                "importTaskCode" to impCode,
                "lines" to listOf(
                    mapOf("toWarehouseCode" to whTo, "skuCode" to sku, "quantity" to 5)
                )
            )
        )
        transfer.put<Map<String, Any>>("/api/transfer-plan/code/$planCode/submit")
        transfer.post<Map<String, Any>>(
            "/api/transfer-order",
            mapOf(
                "transferOrderCode" to to,
                "transferPlanCode" to planCode,
                "fromWarehouseCode" to whFrom,
                "toWarehouseCode" to whTo,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 10))
            )
        )

        assertErrorCode(BusinessException.TRANSFER_PLAN_QUOTA_INSUFFICIENT) {
            transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/confirm")
        }
        // 未确认：状态仍 DRAFT、未建出库单
        val after = transfer.get<TransferOrderResponse>("/api/transfer-order/code/$to")
        assertThat(after.status).isEqualTo("DRAFT")
        assertThat(after.outboundOrderCode).isNull()
    }

    @Test
    fun `plan batch import - per-item results with half success`() {
        val prefix = "TrImport"
        val whTo = fixture.createWarehouse("${prefix}B")
        val planOk = fixture.code("TP-${prefix}1")
        val planMissing = fixture.code("TP-${prefix}MISSING")
        val imp1 = fixture.code("IMP-${prefix}1")
        val imp2 = fixture.code("IMP-${prefix}2")
        transfer.post<Map<String, Any>>("/api/transfer-plan", mapOf("transferPlanCode" to planOk))
        val results = transfer.post<List<ImportQuotaBatchResultResponse>>(
            "/api/transfer-plan/import-batches",
            listOf(
                mapOf(
                    "transferPlanCode" to planOk,
                    "importTaskCode" to imp1,
                    "lines" to listOf(mapOf("toWarehouseCode" to whTo, "skuCode" to "SKU-A", "quantity" to 5))
                ),
                mapOf(
                    "transferPlanCode" to planMissing, // 不存在 → 该条失败
                    "importTaskCode" to imp2,
                    "lines" to listOf(mapOf("toWarehouseCode" to whTo, "skuCode" to "SKU-B", "quantity" to 5))
                )
            )
        )
        assertThat(results).hasSize(2)
        assertThat(results[0].succeeded).isTrue()
        assertThat(results[1].succeeded).isFalse()
        assertThat(results[1].code).isEqualTo(BusinessException.TRANSFER_PLAN_NOT_FOUND)
        // 重复 importTaskCode 整批拒绝（幂等）
        assertErrorCode(BusinessException.QUOTA_BATCH_IMPORT_DUPLICATE) {
            transfer.post<Map<String, Any>>(
                "/api/transfer-plan/code/$planOk/quota-batches",
                mapOf(
                    "importTaskCode" to imp1,
                    "lines" to listOf(mapOf("toWarehouseCode" to whTo, "skuCode" to "SKU-C", "quantity" to 1))
                )
            )
        }
    }

    @Test
    fun `fulfillment cancel - member orders roll back to CONFIRMED and can re-fulfill`() {
        val prefix = "TrFfCancel"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A")
        val whTo = fixture.createWarehouse("${prefix}B")
        val channel = fixture.createChannel(prefix, carrier = "DHL")
        fixture.seedStock(whFrom, sku, 10, prefix)
        val to = fixture.createTransfer(prefix, whFrom, whTo, items = listOf(sku to 10))

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/confirm")
        val tf1 = fixture.createFulfillment(prefix, listOf(to))
        fixture.packFulfillment(tf1, listOf(Triple(prefix, listOf(sku to 10), to)))
        // 交运前人工取消履约
        transfer.put<Map<String, Any>>("/api/transfer-fulfillment/code/$tf1/cancel")

        // 成员单回退 CONFIRMED、解挂（事件异步，等待生效）
        awaitUntil {
            val order = transfer.get<TransferOrderResponse>("/api/transfer-order/code/$to")
            order.status == "CONFIRMED" && order.fulfillmentCode == null
        }

        // 可重新组履约走完整链路
        val tf2 = fixture.createFulfillment("${prefix}R", listOf(to))
        val boxes = fixture.packFulfillment(tf2, listOf(Triple("${prefix}R", listOf(sku to 10), to)))
        val shipmentCode = fixture.dispatch(tf2, boxes, channel)
        awaitTransferStatus(to, "IN_TRANSIT")
        moveMpsToCompleted(shipmentCode, boxes)
        awaitTransferStatus(to, "COMPLETED")
        awaitUntil("目标仓库存签收入账") {
            val dstInv = inventory.get<InventoryResponse>("/api/inventory/$whTo/$sku")
            dstInv.availableQty == 10 && dstInv.inTransitQty == 0
        }
    }

    @Test
    fun `cancel from CONFIRMED unlocks source stock`() {
        val prefix = "TrCancel"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A")
        val whTo = fixture.createWarehouse("${prefix}B")
        fixture.seedStock(whFrom, sku, 10, prefix)
        val to = fixture.createTransfer(prefix, whFrom, whTo, items = listOf(sku to 10))

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/confirm")
        val locked = inventory.get<InventoryResponse>("/api/inventory/$whFrom/$sku")
        assertThat(locked.availableQty).isEqualTo(0)
        assertThat(locked.lockedQty).isEqualTo(10)

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/cancel")
        val unlocked = inventory.get<InventoryResponse>("/api/inventory/$whFrom/$sku")
        assertThat(unlocked.availableQty).isEqualTo(10)
        assertThat(unlocked.lockedQty).isEqualTo(0)
    }

    @Test
    fun `dispatch with mismatched destination warehouses rejected at fulfillment create 5032`() {
        val prefix = "TrMismatch"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A")
        val whTo1 = fixture.createWarehouse("${prefix}B1")
        val whTo2 = fixture.createWarehouse("${prefix}B2")
        fixture.seedStock(whFrom, sku, 20, prefix)
        val to1 = fixture.createTransfer("${prefix}1", whFrom, whTo1, items = listOf(sku to 10))
        val to2 = fixture.createTransfer("${prefix}2", whFrom, whTo2, items = listOf(sku to 10))

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to1/confirm")
        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to2/confirm")
        // 目的仓不同的调拨单不可合并进同一履约
        assertErrorCode(BusinessException.FULFILLMENT_MERGE_POLICY_VIOLATION) {
            fixture.createFulfillment(prefix, listOf(to1, to2))
        }
    }

    @Test
    fun `confirm with insufficient stock fails with 5004`() {
        val prefix = "TrNoStock"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A")
        val whTo = fixture.createWarehouse("${prefix}B")
        fixture.seedStock(whFrom, sku, 5, prefix)
        val to = fixture.createTransfer(prefix, whFrom, whTo, items = listOf(sku to 10))

        assertErrorCode(BusinessException.INSUFFICIENT_AVAILABLE) {
            transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/confirm")
        }
    }

    /** 把物流侧的 MPS 从 CREATED 一路推进到 COMPLETED：dispatch → 逐箱 deliver。 */
    private fun moveMpsToCompleted(shipmentCode: String, boxCodes: List<String>) {
        logistics.put<Map<String, Any>>("/api/multi-package-shipment/code/$shipmentCode/dispatch")
        boxCodes.forEach { boxCode ->
            logistics.put<Map<String, Any>>(
                "/api/multi-package-shipment/code/$shipmentCode/deliver-box",
                mapOf("boxCode" to boxCode)
            )
        }
    }

    private fun awaitTransferStatus(code: String, expected: String) {
        awaitUntil("调拨单状态 $expected") {
            transfer.get<TransferOrderResponse>("/api/transfer-order/code/$code").status == expected
        }
    }

    private fun awaitUntil(description: String = "", condition: () -> Boolean) {
        await()
            .atMost(Duration.ofSeconds(15))
            .pollInterval(Duration.ofMillis(500))
            .untilAsserted { assertThat(condition()).`as`(description).isTrue() }
    }
}
