package cc.miaooo.waves.test.integration

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.test.common.PurchaseOrderResponse
import cc.miaooo.waves.test.common.ReceiveOrderResponse
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.SettlementItemResponse
import cc.miaooo.waves.test.common.SettlementOrderResponse
import cc.miaooo.waves.test.common.ShipmentResponse
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.TestFixture
import cc.miaooo.waves.test.common.assertErrorCode
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Duration

@Tag("integration")
class SettlementE2ETest {

    private val settlement = TestClient.forService(ServiceUrls.SETTLEMENT)
    private val purchase = TestClient.forService(ServiceUrls.PURCHASE)
    private val logistics = TestClient.forService(ServiceUrls.LOGISTICS)
    private val fixture = TestFixture()

    /** Walk a PO through to RECEIVE confirmation; returns the RO code. */
    private fun receivePurchaseOrder(
        prefix: String, supplier: String, wh: String, sku: String,
        quantity: Int, unitPrice: BigDecimal
    ): String {
        val po = fixture.code("PO-$prefix")
        val ro = fixture.code("RO-$prefix")
        purchase.post<Map<String, Any>>(
            "/api/purchase-order",
            mapOf(
                "purchaseOrderCode" to po,
                "supplierCode" to supplier,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to quantity, "unitPrice" to unitPrice))
            )
        )
        purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/submit")
        purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/confirm")
        purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/ship")
        purchase.post<Map<String, Any>>(
            "/api/receive-order",
            mapOf(
                "receiveOrderCode" to ro,
                "supplierCode" to supplier,
                "warehouseCode" to wh,
                "items" to listOf(mapOf("purchaseOrderCode" to po, "skuCode" to sku, "quantity" to quantity))
            )
        )
        purchase.put<ReceiveOrderResponse>("/api/receive-order/code/$ro/confirm")
        return ro
    }

    @Test
    fun `purchase receive generates positive payable settlement item`() {
        val prefix = "StlP2I"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)

        val ro = receivePurchaseOrder(prefix, supplier, wh, sku, quantity = 10, unitPrice = BigDecimal("100"))

        val item = awaitSettlementItem("PURCHASE_INBOUND", "IB-$ro")
        assertThat(item.direction).isEqualTo("PAYABLE")
        assertThat(item.counterpartyType).isEqualTo("SUPPLIER")
        assertThat(item.counterpartyCode).isEqualTo(supplier)
        assertThat(item.amount).isEqualByComparingTo("1000") // 10 * 100
        assertThat(item.settlementOrderCode).isNull()
    }

    @Test
    fun `purchase return generates negative payable item for same supplier`() {
        val prefix = "StlReturn"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)
        val po = fixture.code("PO-$prefix")
        val ro = fixture.code("RO-$prefix")
        val returnCode = fixture.code("PR-$prefix")

        // receive 10 units first so we can return against them
        purchase.post<Map<String, Any>>(
            "/api/purchase-order",
            mapOf(
                "purchaseOrderCode" to po,
                "supplierCode" to supplier,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 10, "unitPrice" to BigDecimal("100")))
            )
        )
        purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/submit")
        purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/confirm")
        purchase.put<PurchaseOrderResponse>("/api/purchase-order/code/$po/ship")
        purchase.post<Map<String, Any>>(
            "/api/receive-order",
            mapOf(
                "receiveOrderCode" to ro,
                "supplierCode" to supplier,
                "warehouseCode" to wh,
                "items" to listOf(mapOf("purchaseOrderCode" to po, "skuCode" to sku, "quantity" to 10))
            )
        )
        purchase.put<ReceiveOrderResponse>("/api/receive-order/code/$ro/confirm")

        // create + submit + confirm a purchase return for 3 units
        purchase.post<Map<String, Any>>(
            "/api/purchase-return",
            mapOf(
                "returnCode" to returnCode,
                "supplierCode" to supplier,
                "purchaseOrderCode" to po,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 3, "unitPrice" to BigDecimal("100")))
            )
        )
        purchase.put<Map<String, Any>>("/api/purchase-return/code/$returnCode/submit")
        purchase.put<Map<String, Any>>("/api/purchase-return/code/$returnCode/confirm")

        val item = awaitSettlementItem("PURCHASE_RETURN", returnCode)
        assertThat(item.direction).isEqualTo("PAYABLE")
        assertThat(item.counterpartyCode).isEqualTo(supplier)
        assertThat(item.amount).isEqualByComparingTo("-300") // -3 * 100
    }

    @Test
    fun `shipment complete generates freight payable item`() {
        val prefix = "StlShp"
        val channel = fixture.createChannel(prefix, carrier = "DHL")
        fixture.createFreightTemplate(prefix, channel)

        val shipmentCode = fixture.code("SHP-$prefix")
        logistics.post<ShipmentResponse>(
            "/api/shipment",
            mapOf(
                "shipmentCode" to shipmentCode,
                "packageCode" to fixture.code("PKG-$prefix"),
                "channelCode" to channel,
                "destinationCountry" to "US",
                "destinationZone" to "北美",
                "weight" to BigDecimal("1.2")
            )
        )
        logistics.put<ShipmentResponse>("/api/shipment/code/$shipmentCode/print-label")
        logistics.put<ShipmentResponse>("/api/shipment/code/$shipmentCode/pick-up")
        // DELIVERED event → eligible for complete
        logistics.post<Map<String, Any>>(
            "/api/shipment/code/$shipmentCode/event",
            mapOf("location" to "US", "description" to "delivered", "statusCode" to "DELIVERED")
        )
        logistics.put<ShipmentResponse>("/api/shipment/code/$shipmentCode/complete")

        val item = awaitSettlementItem("SHIPMENT_FREIGHT", shipmentCode)
        assertThat(item.direction).isEqualTo("PAYABLE")
        assertThat(item.counterpartyType).isEqualTo("LOGISTICS")
        assertThat(item.counterpartyCode).isEqualTo(channel)
        // freight = 80 + 2*25 = 130
        assertThat(item.amount).isEqualByComparingTo("130")
    }

    @Test
    fun `period aggregation absorbs matching unbilled items`() {
        val prefix = "StlAgg"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)

        // Two separate receives against the same supplier
        val roA = receivePurchaseOrder("${prefix}A", supplier, wh, sku, quantity = 5, unitPrice = BigDecimal("100"))
        val roB = receivePurchaseOrder("${prefix}B", supplier, wh, sku, quantity = 3, unitPrice = BigDecimal("100"))
        awaitSettlementItem("PURCHASE_INBOUND", "IB-$roA")
        awaitSettlementItem("PURCHASE_INBOUND", "IB-$roB")

        val before = settlement.getAllPages<SettlementItemResponse>("/api/settlement-item?unbilled=true&direction=PAYABLE")
            .filter { it.counterpartyCode == supplier }
        assertThat(before).hasSize(2)

        val code = fixture.createSettlementOrder(prefix, counterpartyCode = supplier)

        val so = settlement.get<SettlementOrderResponse>("/api/settlement-order/code/$code")
        assertThat(so.status).isEqualTo("DRAFT")
        assertThat(so.items).hasSize(2)
        assertThat(so.totalAmount).isEqualByComparingTo("800") // 500 + 300
        // Items now bound
        so.items.forEach { assertThat(it.settlementOrderCode).isEqualTo(code) }
    }

    @Test
    fun `duplicate period for same counterparty and direction fails with 3008`() {
        val prefix = "StlDup"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)
        val ro = receivePurchaseOrder(prefix, supplier, wh, sku, quantity = 1, unitPrice = BigDecimal("10"))
        awaitSettlementItem("PURCHASE_INBOUND", "IB-$ro")

        val periodStart = java.time.LocalDate.now().withDayOfMonth(1)
        val periodEnd = java.time.LocalDate.now()
        fixture.createSettlementOrder(prefix, counterpartyCode = supplier, periodStart = periodStart, periodEnd = periodEnd)

        assertErrorCode(BusinessException.SETTLEMENT_PERIOD_DUPLICATE) {
            fixture.createSettlementOrder("${prefix}-2", counterpartyCode = supplier, periodStart = periodStart, periodEnd = periodEnd)
        }
    }

    @Test
    fun `full status flow draft to closed with payments`() {
        val prefix = "StlFlow"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)
        val ro = receivePurchaseOrder(prefix, supplier, wh, sku, quantity = 10, unitPrice = BigDecimal("100"))
        awaitSettlementItem("PURCHASE_INBOUND", "IB-$ro")

        val code = fixture.createSettlementOrder(prefix, counterpartyCode = supplier)
        val so0 = settlement.get<SettlementOrderResponse>("/api/settlement-order/code/$code")
        assertThat(so0.totalAmount).isEqualByComparingTo("1000")
        assertThat(so0.paidAmount).isEqualByComparingTo("0")

        val confirmed = settlement.put<SettlementOrderResponse>("/api/settlement-order/code/$code/confirm")
        assertThat(confirmed.status).isEqualTo("CONFIRMED")

        val reconciled = settlement.put<SettlementOrderResponse>("/api/settlement-order/code/$code/reconcile")
        assertThat(reconciled.status).isEqualTo("RECONCILED")

        // partial payment
        fixture.createPayment("${prefix}A", code, BigDecimal("400"))
        val afterPartial = settlement.get<SettlementOrderResponse>("/api/settlement-order/code/$code")
        assertThat(afterPartial.status).isEqualTo("PARTIALLY_PAID")
        assertThat(afterPartial.paidAmount).isEqualByComparingTo("400")

        // remaining
        fixture.createPayment("${prefix}B", code, BigDecimal("600"))
        val afterPaid = settlement.get<SettlementOrderResponse>("/api/settlement-order/code/$code")
        assertThat(afterPaid.status).isEqualTo("PAID")
        assertThat(afterPaid.paidAmount).isEqualByComparingTo("1000")

        val closed = settlement.put<SettlementOrderResponse>("/api/settlement-order/code/$code/close")
        assertThat(closed.status).isEqualTo("CLOSED")
    }

    @Test
    fun `payment exceeding total fails with 3006`() {
        val prefix = "StlOver"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)
        val ro = receivePurchaseOrder(prefix, supplier, wh, sku, quantity = 1, unitPrice = BigDecimal("50"))
        awaitSettlementItem("PURCHASE_INBOUND", "IB-$ro")

        val code = fixture.createSettlementOrder(prefix, counterpartyCode = supplier)
        settlement.put<SettlementOrderResponse>("/api/settlement-order/code/$code/confirm")
        settlement.put<SettlementOrderResponse>("/api/settlement-order/code/$code/reconcile")

        assertErrorCode(BusinessException.PAYMENT_EXCEEDS_TOTAL) {
            fixture.createPayment(prefix, code, BigDecimal("100"))
        }
    }

    @Test
    fun `cancel in DRAFT releases items back to unbilled`() {
        val prefix = "StlCancel"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)
        val ro = receivePurchaseOrder(prefix, supplier, wh, sku, quantity = 2, unitPrice = BigDecimal("50"))
        awaitSettlementItem("PURCHASE_INBOUND", "IB-$ro")

        val code = fixture.createSettlementOrder(prefix, counterpartyCode = supplier)
        val before = settlement.get<SettlementOrderResponse>("/api/settlement-order/code/$code")
        assertThat(before.items).hasSize(1)
        assertThat(before.totalAmount).isEqualByComparingTo("100")

        settlement.put<SettlementOrderResponse>("/api/settlement-order/code/$code/cancel")

        val soAfter = settlement.get<SettlementOrderResponse>("/api/settlement-order/code/$code")
        assertThat(soAfter.status).isEqualTo("CANCELLED")
        assertThat(soAfter.items).isEmpty()
        assertThat(soAfter.totalAmount).isEqualByComparingTo("0")

        // unbilled list should contain the released item
        val unbilled = settlement.getAllPages<SettlementItemResponse>("/api/settlement-item?unbilled=true&direction=PAYABLE")
            .filter { it.counterpartyCode == supplier }
        assertThat(unbilled).hasSize(1)
        assertThat(unbilled[0].settlementOrderCode).isNull()
    }

    @Test
    fun `direction mismatch on payment fails with 3009`() {
        val prefix = "StlDir"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)
        val ro = receivePurchaseOrder(prefix, supplier, wh, sku, quantity = 1, unitPrice = BigDecimal("100"))
        awaitSettlementItem("PURCHASE_INBOUND", "IB-$ro")

        val code = fixture.createSettlementOrder(prefix, counterpartyCode = supplier)
        settlement.put<SettlementOrderResponse>("/api/settlement-order/code/$code/confirm")
        settlement.put<SettlementOrderResponse>("/api/settlement-order/code/$code/reconcile")

        // PAYABLE order, but try to record a RECEIPT
        assertErrorCode(BusinessException.PAYMENT_DIRECTION_MISMATCH) {
            fixture.createPayment(prefix, code, BigDecimal("50"), direction = "RECEIPT")
        }
    }

    @Test
    fun `cancel rejected when payments exist`() {
        val prefix = "StlCancelPay"
        val sku = fixture.createSku(prefix)
        val wh = fixture.createWarehouse(prefix)
        val supplier = fixture.createSupplier(prefix)
        val ro = receivePurchaseOrder(prefix, supplier, wh, sku, quantity = 4, unitPrice = BigDecimal("25"))
        awaitSettlementItem("PURCHASE_INBOUND", "IB-$ro")

        val code = fixture.createSettlementOrder(prefix, counterpartyCode = supplier)
        settlement.put<SettlementOrderResponse>("/api/settlement-order/code/$code/confirm")
        settlement.put<SettlementOrderResponse>("/api/settlement-order/code/$code/reconcile")
        fixture.createPayment(prefix, code, BigDecimal("50"))

        assertErrorCode(BusinessException.SETTLEMENT_STATUS_INVALID) {
            settlement.put<SettlementOrderResponse>("/api/settlement-order/code/$code/cancel")
        }
    }

    /** Settlement items now arrive via Kafka — poll the by-source endpoint until the item lands. */
    private fun awaitSettlementItem(sourceType: String, sourceCode: String): SettlementItemResponse {
        await()
            .atMost(Duration.ofSeconds(10))
            .pollInterval(Duration.ofMillis(500))
            .untilAsserted {
                val item = settlement.getOrNull<SettlementItemResponse>(
                    "/api/settlement-item/by-source/$sourceType/$sourceCode"
                )
                assertThat(item).isNotNull()
            }
        return settlement.get("/api/settlement-item/by-source/$sourceType/$sourceCode")
    }
}
