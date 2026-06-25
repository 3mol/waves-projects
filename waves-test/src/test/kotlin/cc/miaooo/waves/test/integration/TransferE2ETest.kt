package cc.miaooo.waves.test.integration

import cc.miaooo.waves.test.common.InventoryResponse
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.TestFixture
import cc.miaooo.waves.test.common.TransferOrderResponse
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.Duration

@Tag("integration")
class TransferE2ETest {

    private val inventory = TestClient(ServiceUrls.INVENTORY)
    private val logistics = TestClient(ServiceUrls.LOGISTICS)
    private val transfer = TestClient(ServiceUrls.TRANSFER)
    private val fixture = TestFixture()

    @Test
    fun `happy path - full cycle drives stock from source to target`() {
        val prefix = "TrHappy"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A", "源仓")
        val whTo = fixture.createWarehouse("${prefix}B", "目标仓")
        val channel = fixture.createChannel(prefix, carrier = "DHL")
        fixture.seedStock(whFrom, sku, 10, prefix)
        val to = fixture.createTransfer(prefix, whFrom, whTo, items = listOf(sku to 10))

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/confirm")
        val box = fixture.addBox(to, prefix, items = listOf(sku to 10))
        val shipmentCode = fixture.dispatch(listOf(box), channel)

        // 推进 MPS（logistics 侧）
        moveMpsToCompleted(shipmentCode, listOf(box))

        // 等待 transfer 异步推进到 COMPLETED
        awaitTransferStatus(to, "COMPLETED")

        // 源仓：available=0、locked=0
        val srcInv = inventory.get<InventoryResponse>("/api/inventory/$whFrom/$sku")
        assertThat(srcInv.availableQty).isEqualTo(0)
        assertThat(srcInv.lockedQty).isEqualTo(0)
        // 目标仓：available=10、inTransit=0
        val dstInv = inventory.get<InventoryResponse>("/api/inventory/$whTo/$sku")
        assertThat(dstInv.availableQty).isEqualTo(10)
        assertThat(dstInv.inTransitQty).isEqualTo(0)
    }

    @Test
    fun `multi-box partial dispatch - first box DISPATCHING, second box IN_TRANSIT`() {
        val prefix = "TrMulti"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A")
        val whTo = fixture.createWarehouse("${prefix}B")
        val channel = fixture.createChannel(prefix, carrier = "DHL")
        fixture.seedStock(whFrom, sku, 10, prefix)
        val to = fixture.createTransfer(prefix, whFrom, whTo, items = listOf(sku to 10))

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/confirm")
        val box1 = fixture.addBox(to, "${prefix}1", items = listOf(sku to 4))
        val box2 = fixture.addBox(to, "${prefix}2", items = listOf(sku to 6))

        // 第一次交运 1 箱
        fixture.dispatch(listOf(box1), channel)
        val after1 = transfer.get<TransferOrderResponse>("/api/transfer-order/code/$to")
        assertThat(after1.status).isEqualTo("DISPATCHING")
        assertThat(after1.items[0].dispatchedQuantity).isEqualTo(4)

        // 第二次交运剩余
        fixture.dispatch(listOf(box2), channel)
        val after2 = transfer.get<TransferOrderResponse>("/api/transfer-order/code/$to")
        assertThat(after2.status).isEqualTo("IN_TRANSIT")
        assertThat(after2.items[0].dispatchedQuantity).isEqualTo(10)
    }

    @Test
    fun `cross-transfer merge dispatch - two transfers one shipment`() {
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
        val box1 = fixture.addBox(to1, "${prefix}1", items = listOf(sku1 to 5))
        val box2 = fixture.addBox(to2, "${prefix}2", items = listOf(sku2 to 5))

        // 一次交运 2 箱（属于不同调拨）
        val shipmentCode = fixture.dispatch(listOf(box1, box2), channel)
        val mps = logistics.get<Map<String, Any>>("/api/multi-package-shipment/code/$shipmentCode")
        @Suppress("UNCHECKED_CAST")
        val boxes = mps["boxes"] as List<Map<String, Any>>
        assertThat(boxes.map { it["boxCode"] as String }).containsExactlyInAnyOrder(box1, box2)
    }

    @Test
    fun `dispatch with mismatched destination warehouses fails with 5020`() {
        val prefix = "TrMismatch"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A")
        val whTo1 = fixture.createWarehouse("${prefix}B1")
        val whTo2 = fixture.createWarehouse("${prefix}B2")
        val channel = fixture.createChannel(prefix, carrier = "DHL")
        fixture.seedStock(whFrom, sku, 20, prefix)
        val to1 = fixture.createTransfer("${prefix}1", whFrom, whTo1, items = listOf(sku to 10))
        val to2 = fixture.createTransfer("${prefix}2", whFrom, whTo2, items = listOf(sku to 10))

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to1/confirm")
        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to2/confirm")
        val box1 = fixture.addBox(to1, "${prefix}1", items = listOf(sku to 10))
        val box2 = fixture.addBox(to2, "${prefix}2", items = listOf(sku to 10))

        assertThatThrownBy {
            fixture.dispatch(listOf(box1, box2), channel)
        }.isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("5020")
    }

    @Test
    fun `partial delivery - two boxes delivered one at a time, completes when all delivered`() {
        val prefix = "TrPartial"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A")
        val whTo = fixture.createWarehouse("${prefix}B")
        val channel = fixture.createChannel(prefix, carrier = "DHL")
        fixture.seedStock(whFrom, sku, 10, prefix)
        val to = fixture.createTransfer(prefix, whFrom, whTo, items = listOf(sku to 10))

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/confirm")
        val box1 = fixture.addBox(to, "${prefix}1", items = listOf(sku to 4))
        val box2 = fixture.addBox(to, "${prefix}2", items = listOf(sku to 6))
        val shipmentCode = fixture.dispatch(listOf(box1, box2), channel)

        moveMpsToCompleted(shipmentCode, listOf(box1, box2))
        awaitTransferStatus(to, "COMPLETED")

        val after = transfer.get<TransferOrderResponse>("/api/transfer-order/code/$to")
        assertThat(after.items[0].deliveredQuantity).isEqualTo(10)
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
        // confirm 后源仓 available=0, locked=10
        val locked = inventory.get<InventoryResponse>("/api/inventory/$whFrom/$sku")
        assertThat(locked.availableQty).isEqualTo(0)
        assertThat(locked.lockedQty).isEqualTo(10)

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/cancel")
        // 取消后源仓 available=10, locked=0
        val unlocked = inventory.get<InventoryResponse>("/api/inventory/$whFrom/$sku")
        assertThat(unlocked.availableQty).isEqualTo(10)
        assertThat(unlocked.lockedQty).isEqualTo(0)
    }

    @Test
    fun `cancel from DISPATCHING fails with 5016`() {
        val prefix = "TrCancelFail"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A")
        val whTo = fixture.createWarehouse("${prefix}B")
        val channel = fixture.createChannel(prefix, carrier = "DHL")
        fixture.seedStock(whFrom, sku, 10, prefix)
        val to = fixture.createTransfer(prefix, whFrom, whTo, items = listOf(sku to 10))

        transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/confirm")
        val box1 = fixture.addBox(to, "${prefix}1", items = listOf(sku to 4))
        val box2 = fixture.addBox(to, "${prefix}2", items = listOf(sku to 6))
        fixture.dispatch(listOf(box1), channel)

        assertThatThrownBy {
            transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/cancel")
        }.isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("5016")
    }

    @Test
    fun `confirm with insufficient stock fails with 5004`() {
        val prefix = "TrNoStock"
        val sku = fixture.createSku(prefix)
        val whFrom = fixture.createWarehouse("${prefix}A")
        val whTo = fixture.createWarehouse("${prefix}B")
        fixture.seedStock(whFrom, sku, 5, prefix)
        val to = fixture.createTransfer(prefix, whFrom, whTo, items = listOf(sku to 10))

        assertThatThrownBy {
            transfer.put<TransferOrderResponse>("/api/transfer-order/code/$to/confirm")
        }.isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("5004")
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
        await()
            .atMost(Duration.ofSeconds(15))
            .pollInterval(Duration.ofMillis(500))
            .untilAsserted {
                val order = transfer.get<TransferOrderResponse>("/api/transfer-order/code/$code")
                assertThat(order.status).isEqualTo(expected)
            }
    }
}
