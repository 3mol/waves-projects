package cc.miaooo.waves.test.integration

import cc.miaooo.waves.test.common.InventoryResponse
import cc.miaooo.waves.test.common.InventoryTransactionResponse
import cc.miaooo.waves.test.common.PurchaseOrderResponse
import cc.miaooo.waves.test.common.ReceiveOrderResponse
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.TestFixture
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal

@Tag("integration")
class PurchaseToInventoryE2ETest {

    private val purchase = TestClient(ServiceUrls.PURCHASE)
    private val inventory = TestClient(ServiceUrls.INVENTORY)
    private val fixture = TestFixture()

    @Test
    fun `purchase receive drives PO to PARTIAL_RECEIVED and creates inbound in inventory`() {
        val prefix = "P2IPartial"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)
        val po = fixture.code("PO-$prefix")
        val ro = fixture.code("RO-$prefix")

        // PO DRAFT → SUBMITTED → CONFIRMED → SHIPPED
        createPurchaseOrder(po, supplier, sku, quantity = 100, unitPrice = 4500)
        assertThat(purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/submit").status)
            .isEqualTo("SUBMITTED")
        assertThat(purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/confirm").status)
            .isEqualTo("CONFIRMED")
        assertThat(purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/ship").status)
            .isEqualTo("SHIPPED")

        // Receive 80 of 100
        createReceiveOrder(ro, supplier, wh, po, sku, quantity = 80)
        val confirmed = purchase.put<ReceiveOrderResponse>("/api/receive-order/code/$ro/confirm")
        assertThat(confirmed.status).isEqualTo("CONFIRMED")

        // PO should reflect PARTIAL_RECEIVED with receivedQuantity=80
        val poAfter = purchase.get<PurchaseOrderResponse>("/api/purchase-order/code/$po")
        assertThat(poAfter.status).isEqualTo("PARTIAL_RECEIVED")
        assertThat(poAfter.items).hasSize(1)
        assertThat(poAfter.items[0].receivedQuantity).isEqualTo(80)

        // Inventory should reflect +80 available
        val inv = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(inv.availableQty).isEqualTo(80)

        // Transaction should be recorded under PURCHASE_INBOUND
        val txs = inventory.get<Array<InventoryTransactionResponse>>(
            "/api/inventory/transaction?warehouseCode=$wh&skuCode=$sku"
        )
        val purchaseInbound = txs.find { it.txType == "PURCHASE_INBOUND" }
        assertThat(purchaseInbound).isNotNull
        assertThat(purchaseInbound!!.quantity).isEqualTo(80)
        assertThat(purchaseInbound.balanceBefore).isEqualTo(0)
        assertThat(purchaseInbound.balanceAfter).isEqualTo(80)
        assertThat(purchaseInbound.referenceCode).isEqualTo("IB-$ro")
    }

    @Test
    fun `full receive drives PO to FULLY_RECEIVED`() {
        val prefix = "P2IFull"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)
        val po = fixture.code("PO-$prefix")
        val ro = fixture.code("RO-$prefix")

        createPurchaseOrder(po, supplier, sku, quantity = 50, unitPrice = 100)
        purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/submit")
        purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/confirm")
        purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/ship")

        createReceiveOrder(ro, supplier, wh, po, sku, quantity = 50)
        purchase.put<ReceiveOrderResponse>("/api/receive-order/code/$ro/confirm")

        val poAfter = purchase.get<PurchaseOrderResponse>("/api/purchase-order/code/$po")
        assertThat(poAfter.status).isEqualTo("FULLY_RECEIVED")
        assertThat(poAfter.items[0].receivedQuantity).isEqualTo(50)

        val inv = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(inv.availableQty).isEqualTo(50)
    }

    @Test
    fun `multi-PO receive in single RO aggregates stock by SKU`() {
        val prefix = "P2IMulti"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)
        val poA = fixture.code("PO-A-$prefix")
        val poB = fixture.code("PO-B-$prefix")
        val ro = fixture.code("RO-$prefix")

        // Two POs of the same SKU from the same supplier
        createPurchaseOrder(poA, supplier, sku, quantity = 100, unitPrice = 100)
        createPurchaseOrder(poB, supplier, sku, quantity = 50, unitPrice = 110)
        listOf(poA, poB).forEach {
            purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$it/submit")
            purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$it/confirm")
            purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$it/ship")
        }

        // Single RO receiving from both POs
        purchase.post<ReceiveOrderResponse>(
            "/api/receive-order",
            mapOf(
                "receiveOrderCode" to ro,
                "supplierCode" to supplier,
                "warehouseCode" to wh,
                "items" to listOf(
                    mapOf("purchaseOrderCode" to poA, "skuCode" to sku, "quantity" to 80),
                    mapOf("purchaseOrderCode" to poB, "skuCode" to sku, "quantity" to 50)
                )
            )
        )
        purchase.put<ReceiveOrderResponse>("/api/receive-order/code/$ro/confirm")

        val poAResp = purchase.get<PurchaseOrderResponse>("/api/purchase-order/code/$poA")
        val poBResp = purchase.get<PurchaseOrderResponse>("/api/purchase-order/code/$poB")
        assertThat(poAResp.status).isEqualTo("PARTIAL_RECEIVED")
        assertThat(poAResp.items[0].receivedQuantity).isEqualTo(80)
        assertThat(poBResp.status).isEqualTo("FULLY_RECEIVED")
        assertThat(poBResp.items[0].receivedQuantity).isEqualTo(50)

        // Aggregated: 80 + 50 = 130
        val inv = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(inv.availableQty).isEqualTo(130)

        // Single PURCHASE_INBOUND transaction with aggregated quantity
        val txs = inventory.get<Array<InventoryTransactionResponse>>(
            "/api/inventory/transaction?warehouseCode=$wh&skuCode=$sku"
        ).filter { it.txType == "PURCHASE_INBOUND" }
        assertThat(txs).hasSize(1)
        assertThat(txs[0].quantity).isEqualTo(130)
    }

    @Test
    fun `receive quantity exceeding PO remaining fails with code 4008`() {
        val prefix = "P2IOverReceive"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)
        val po = fixture.code("PO-$prefix")
        val ro = fixture.code("RO-$prefix")

        createPurchaseOrder(po, supplier, sku, quantity = 10, unitPrice = 100)
        purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/submit")
        purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/confirm")
        purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/ship")

        assertThatThrownBy {
            createReceiveOrder(ro, supplier, wh, po, sku, quantity = 999)
        }.isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("4008")
    }

    @Test
    fun `invalid PO state transition rejected with code 4005`() {
        val prefix = "P2IState"
        val sku = fixture.createSku(prefix)
        val supplier = fixture.createSupplier(prefix)
        val po = fixture.code("PO-$prefix")

        createPurchaseOrder(po, supplier, sku, quantity = 10, unitPrice = 100)

        // Cannot confirm a DRAFT PO (must submit first)
        assertThatThrownBy {
            purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/confirm")
        }.isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("4005")
    }

    private fun createPurchaseOrder(
        code: String,
        supplierCode: String,
        skuCode: String,
        quantity: Int,
        unitPrice: Int
    ): PurchaseOrderResponse {
        return purchase.post(
            "/api/purchase-order",
            mapOf(
                "purchaseOrderCode" to code,
                "supplierCode" to supplierCode,
                "items" to listOf(
                    mapOf("skuCode" to skuCode, "quantity" to quantity, "unitPrice" to BigDecimal(unitPrice))
                )
            )
        )
    }

    private fun createReceiveOrder(
        code: String,
        supplierCode: String,
        warehouseCode: String,
        purchaseOrderCode: String,
        skuCode: String,
        quantity: Int
    ): ReceiveOrderResponse {
        return purchase.post(
            "/api/receive-order",
            mapOf(
                "receiveOrderCode" to code,
                "supplierCode" to supplierCode,
                "warehouseCode" to warehouseCode,
                "items" to listOf(
                    mapOf(
                        "purchaseOrderCode" to purchaseOrderCode,
                        "skuCode" to skuCode,
                        "quantity" to quantity
                    )
                )
            )
        )
    }
}
