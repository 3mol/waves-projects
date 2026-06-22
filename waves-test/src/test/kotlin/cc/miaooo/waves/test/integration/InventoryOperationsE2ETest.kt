package cc.miaooo.waves.test.integration

import cc.miaooo.waves.test.common.InboundOrderResponse
import cc.miaooo.waves.test.common.InventoryResponse
import cc.miaooo.waves.test.common.InventoryTransactionResponse
import cc.miaooo.waves.test.common.OutboundOrderResponse
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.TestFixture
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("integration")
class InventoryOperationsE2ETest {

    private val inventory = TestClient(ServiceUrls.INVENTORY)
    private val fixture = TestFixture()

    @Test
    fun `manual inbound adds to available and records transaction`() {
        val prefix = "InvInb"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val ib = fixture.code("IB-$prefix")

        inventory.post<InboundOrderResponse>(
            "/api/inbound-order",
            mapOf(
                "inboundOrderCode" to ib,
                "warehouseCode" to wh,
                "sourceType" to "MANUAL",
                "sourceCode" to fixture.code("SEED-$prefix"),
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 100))
            )
        )
        val confirmed = inventory.put<InboundOrderResponse>("/api/inbound-order/code/$ib/confirm")
        assertThat(confirmed.status).isEqualTo("CONFIRMED")

        val inv = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(inv.availableQty).isEqualTo(100)
        assertThat(inv.lockedQty).isEqualTo(0)
        assertThat(inv.unavailableQty).isEqualTo(0)

        val txs = inventory.get<Array<InventoryTransactionResponse>>(
            "/api/inventory/transaction?warehouseCode=$wh&skuCode=$sku"
        )
        assertThat(txs).hasSize(1)
        assertThat(txs[0].txType).isEqualTo("ADJUSTMENT")
        assertThat(txs[0].quantity).isEqualTo(100)
        assertThat(txs[0].balanceBefore).isEqualTo(0)
        assertThat(txs[0].balanceAfter).isEqualTo(100)
    }

    @Test
    fun `SALES_ORDER outbound locks on create, deducts locked on confirm`() {
        val prefix = "InvObSales"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        fixture.seedStock(wh, sku, 100, prefix)
        val ob = fixture.code("OB-$prefix")

        inventory.post<OutboundOrderResponse>(
            "/api/outbound-order",
            mapOf(
                "outboundOrderCode" to ob,
                "warehouseCode" to wh,
                "sourceType" to "SALES_ORDER",
                "sourceCode" to fixture.code("SO-$prefix"),
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 30))
            )
        )

        // Lock applied: available 100→70, locked 0→30
        val afterLock = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(afterLock.availableQty).isEqualTo(70)
        assertThat(afterLock.lockedQty).isEqualTo(30)

        val confirmed = inventory.put<OutboundOrderResponse>("/api/outbound-order/code/$ob/confirm")
        assertThat(confirmed.status).isEqualTo("CONFIRMED")

        // Deduct from locked: 30→0
        val afterConfirm = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(afterConfirm.availableQty).isEqualTo(70)
        assertThat(afterConfirm.lockedQty).isEqualTo(0)
    }

    @Test
    fun `SALES_ORDER outbound cancel releases lock`() {
        val prefix = "InvObCancel"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        fixture.seedStock(wh, sku, 50, prefix)
        val ob = fixture.code("OB-$prefix")

        inventory.post<OutboundOrderResponse>(
            "/api/outbound-order",
            mapOf(
                "outboundOrderCode" to ob,
                "warehouseCode" to wh,
                "sourceType" to "SALES_ORDER",
                "sourceCode" to fixture.code("SO-$prefix"),
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 20))
            )
        )
        val afterLock = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(afterLock.availableQty).isEqualTo(30)
        assertThat(afterLock.lockedQty).isEqualTo(20)

        val cancelled = inventory.put<OutboundOrderResponse>("/api/outbound-order/code/$ob/cancel")
        assertThat(cancelled.status).isEqualTo("CANCELLED")

        val afterCancel = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(afterCancel.availableQty).isEqualTo(50)
        assertThat(afterCancel.lockedQty).isEqualTo(0)
    }

    @Test
    fun `SALES_ORDER outbound with insufficient available fails with code 5004`() {
        val prefix = "InvObInsufficient"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        fixture.seedStock(wh, sku, 10, prefix)
        val ob = fixture.code("OB-$prefix")

        assertThatThrownBy {
            inventory.post<OutboundOrderResponse>(
                "/api/outbound-order",
                mapOf(
                    "outboundOrderCode" to ob,
                    "warehouseCode" to wh,
                    "sourceType" to "SALES_ORDER",
                    "sourceCode" to fixture.code("SO-$prefix"),
                    "items" to listOf(mapOf("skuCode" to sku, "quantity" to 999))
                )
            )
        }.isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("5004")
    }

    @Test
    fun `quality hold moves available to unavailable, release moves back`() {
        val prefix = "InvQuality"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        fixture.seedStock(wh, sku, 100, prefix)
        val qc = fixture.code("QC-$prefix")

        inventory.post<Unit>(
            "/api/inventory/quality-hold",
            mapOf(
                "warehouseCode" to wh, "skuCode" to sku, "quantity" to 15,
                "referenceCode" to qc, "referenceType" to "QUALITY_CHECK"
            )
        )
        val afterHold = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(afterHold.availableQty).isEqualTo(85)
        assertThat(afterHold.unavailableQty).isEqualTo(15)

        inventory.post<Unit>(
            "/api/inventory/quality-release",
            mapOf(
                "warehouseCode" to wh, "skuCode" to sku, "quantity" to 15,
                "referenceCode" to qc, "referenceType" to "QUALITY_CHECK"
            )
        )
        val afterRelease = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(afterRelease.availableQty).isEqualTo(100)
        assertThat(afterRelease.unavailableQty).isEqualTo(0)
    }

    @Test
    fun `adjustment alters specified qty type and rejects negative result`() {
        val prefix = "InvAdjust"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        fixture.seedStock(wh, sku, 50, prefix)
        val adj = fixture.code("ADJ-$prefix")

        inventory.post<Unit>(
            "/api/inventory/adjustment",
            mapOf(
                "warehouseCode" to wh, "skuCode" to sku, "qtyType" to "AVAILABLE",
                "quantity" to -10, "referenceCode" to adj, "referenceType" to "STOCKTAKE"
            )
        )
        val after = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(after.availableQty).isEqualTo(40)

        // Adjustment that would drive balance below zero must fail.
        assertThatThrownBy {
            inventory.post<Unit>(
                "/api/inventory/adjustment",
                mapOf(
                    "warehouseCode" to wh, "skuCode" to sku, "qtyType" to "AVAILABLE",
                    "quantity" to -9999, "referenceCode" to fixture.code("ADJ-BAD-$prefix"),
                    "referenceType" to "STOCKTAKE"
                )
            )
        }.isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("5011")
    }
}
