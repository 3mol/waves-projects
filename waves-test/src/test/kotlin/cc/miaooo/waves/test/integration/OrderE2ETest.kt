package cc.miaooo.waves.test.integration

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.test.common.FulfillmentOrderResponse
import cc.miaooo.waves.test.common.InventoryResponse
import cc.miaooo.waves.test.common.PackageResponse
import cc.miaooo.waves.test.common.SalesOrderResponse
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.TestFixture
import cc.miaooo.waves.test.common.assertErrorCode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("integration")
class OrderE2ETest {

    private val order = TestClient.forService(ServiceUrls.ORDER)
    private val inventory = TestClient.forService(ServiceUrls.INVENTORY)
    private val fixture = TestFixture()

    @Test
    fun `create sales order confirms and lists items`() {
        val prefix = "OrdCreate"
        val sku = fixture.createSku(prefix)
        val platformSku = fixture.createOnSaleGoods(prefix, sku)
        val so = fixture.createSalesOrder(prefix, listOf(Triple(platformSku, 2, 5999)))

        val created = order.get<SalesOrderResponse>("/api/sales-order/code/$so")
        assertThat(created.status).isEqualTo("PENDING")
        assertThat(created.items).hasSize(1)
        assertThat(created.items[0].platformSku).isEqualTo(platformSku)
        assertThat(created.items[0].productSku).isEqualTo(sku)
        assertThat(created.items[0].quantity).isEqualTo(2)

        val confirmed = order.put<SalesOrderResponse>("/api/sales-order/code/$so/confirm")
        assertThat(confirmed.status).isEqualTo("CONFIRMED")
    }

    @Test
    fun `sales order with mismatched salesPlatform fails with 2012`() {
        val prefix = "OrdPlatMismatch"
        val sku = fixture.createSku(prefix)
        val shopCode = fixture.createShop(prefix, "AMAZON")
        val platformSku = fixture.createOnSaleGoods(prefix, sku, salesPlatform = "AMAZON", shopCode = shopCode)

        assertErrorCode(BusinessException.SALES_ORDER_PLATFORM_MISMATCH) {
            fixture.createSalesOrder(
                prefix,
                listOf(Triple(platformSku, 1, 100)),
                salesPlatform = "INDEPENDENT",
                shopCode = shopCode,
            )
        }
    }

    @Test
    fun `fulfillment order locks inventory and advances sales order to FULFILLING`() {
        val prefix = "OrdLock"
        val sku = fixture.createSku(prefix)
        val platformSku = fixture.createOnSaleGoods(prefix, sku)
        val wh = fixture.createWarehouse(prefix)
        fixture.seedStock(wh, sku, 100, prefix)
        val so = fixture.createSalesOrder(prefix, listOf(Triple(platformSku, 10, 100)))

        order.put<SalesOrderResponse>("/api/sales-order/code/$so/confirm")

        val fo = fixture.code("FO-$prefix")
        order.post<FulfillmentOrderResponse>(
            "/api/fulfillment-order",
            mapOf(
                "fulfillmentOrderCode" to fo,
                "salesOrderCode" to so,
                "warehouseCode" to wh,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 10))
            )
        )

        // Sales order should be FULFILLING
        val soAfter = order.get<SalesOrderResponse>("/api/sales-order/code/$so")
        assertThat(soAfter.status).isEqualTo("FULFILLING")

        // Inventory lock: available 100→90, locked 0→10
        val inv = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(inv.availableQty).isEqualTo(90)
        assertThat(inv.lockedQty).isEqualTo(10)

        val foResp = order.get<FulfillmentOrderResponse>("/api/fulfillment-order/code/$fo")
        assertThat(foResp.outboundOrderCode).startsWith("OB-")
    }

    @Test
    fun `cancelling fulfillment releases locked stock and reverts sales order to CONFIRMED`() {
        val prefix = "OrdFoCancel"
        val sku = fixture.createSku(prefix)
        val platformSku = fixture.createOnSaleGoods(prefix, sku)
        val wh = fixture.createWarehouse(prefix)
        fixture.seedStock(wh, sku, 50, prefix)
        val so = fixture.createSalesOrder(prefix, listOf(Triple(platformSku, 5, 100)))

        order.put<SalesOrderResponse>("/api/sales-order/code/$so/confirm")
        val fo = fixture.code("FO-$prefix")
        order.post<FulfillmentOrderResponse>(
            "/api/fulfillment-order",
            mapOf(
                "fulfillmentOrderCode" to fo,
                "salesOrderCode" to so,
                "warehouseCode" to wh,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 5))
            )
        )

        // Locked
        val lockedInv = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(lockedInv.lockedQty).isEqualTo(5)

        // Cancel
        val cancelled = order.put<FulfillmentOrderResponse>("/api/fulfillment-order/code/$fo/cancel")
        assertThat(cancelled.status).isEqualTo("CANCELLED")

        // Stock released
        val releasedInv = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(releasedInv.lockedQty).isEqualTo(0)
        assertThat(releasedInv.availableQty).isEqualTo(50)

        // SO reverted
        val soAfter = order.get<SalesOrderResponse>("/api/sales-order/code/$so")
        assertThat(soAfter.status).isEqualTo("CONFIRMED")
    }

    @Test
    fun `cancelling sales order cascades to non-shipped fulfillments and releases stock`() {
        val prefix = "OrdSoCancel"
        val sku = fixture.createSku(prefix)
        val platformSku = fixture.createOnSaleGoods(prefix, sku)
        val wh = fixture.createWarehouse(prefix)
        fixture.seedStock(wh, sku, 100, prefix)
        val so = fixture.createSalesOrder(prefix, listOf(Triple(platformSku, 20, 100)))

        order.put<SalesOrderResponse>("/api/sales-order/code/$so/confirm")
        val fo = fixture.code("FO-$prefix")
        order.post<FulfillmentOrderResponse>(
            "/api/fulfillment-order",
            mapOf(
                "fulfillmentOrderCode" to fo,
                "salesOrderCode" to so,
                "warehouseCode" to wh,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 20))
            )
        )

        val soCancelled = order.put<SalesOrderResponse>("/api/sales-order/code/$so/cancel")
        assertThat(soCancelled.status).isEqualTo("CANCELLED")

        val foAfter = order.get<FulfillmentOrderResponse>("/api/fulfillment-order/code/$fo")
        assertThat(foAfter.status).isEqualTo("CANCELLED")

        val inv = inventory.get<InventoryResponse>("/api/inventory/$wh/$sku")
        assertThat(inv.lockedQty).isEqualTo(0)
        assertThat(inv.availableQty).isEqualTo(100)
    }

    @Test
    fun `insufficient available stock rejects fulfillment with inventory code 5004`() {
        val prefix = "OrdInsufficient"
        val sku = fixture.createSku(prefix)
        val platformSku = fixture.createOnSaleGoods(prefix, sku)
        val wh = fixture.createWarehouse(prefix)
        fixture.seedStock(wh, sku, 5, prefix)
        val so = fixture.createSalesOrder(prefix, listOf(Triple(platformSku, 999, 100)))

        order.put<SalesOrderResponse>("/api/sales-order/code/$so/confirm")

        assertErrorCode(BusinessException.INSUFFICIENT_AVAILABLE) {
            order.post<FulfillmentOrderResponse>(
                "/api/fulfillment-order",
                mapOf(
                    "fulfillmentOrderCode" to fixture.code("FO-$prefix"),
                    "salesOrderCode" to so,
                    "warehouseCode" to wh,
                    "items" to listOf(mapOf("skuCode" to sku, "quantity" to 999))
                )
            )
        }
    }

    @Test
    fun `fulfillment qty exceeding order qty fails with code 2009`() {
        val prefix = "OrdQtyExceed"
        val sku = fixture.createSku(prefix)
        val platformSku = fixture.createOnSaleGoods(prefix, sku)
        val wh = fixture.createWarehouse(prefix)
        fixture.seedStock(wh, sku, 100, prefix)
        val so = fixture.createSalesOrder(prefix, listOf(Triple(platformSku, 5, 100)))

        order.put<SalesOrderResponse>("/api/sales-order/code/$so/confirm")

        assertErrorCode(BusinessException.FULFILLMENT_QTY_EXCEED) {
            order.post<FulfillmentOrderResponse>(
                "/api/fulfillment-order",
                mapOf(
                    "fulfillmentOrderCode" to fixture.code("FO-$prefix"),
                    "salesOrderCode" to so,
                    "warehouseCode" to wh,
                    "items" to listOf(mapOf("skuCode" to sku, "quantity" to 10))
                )
            )
        }
    }

    @Test
    fun `multi-warehouse split fulfills same order`() {
        val prefix = "OrdMultiWh"
        val sku = fixture.createSku(prefix)
        val platformSku = fixture.createOnSaleGoods(prefix, sku)
        val wh1 = fixture.createWarehouse("$prefix-1")
        val wh2 = fixture.createWarehouse("$prefix-2")
        fixture.seedStock(wh1, sku, 50, "$prefix-1")
        fixture.seedStock(wh2, sku, 50, "$prefix-2")
        val so = fixture.createSalesOrder(prefix, listOf(Triple(platformSku, 10, 100)))

        order.put<SalesOrderResponse>("/api/sales-order/code/$so/confirm")

        val fo1 = fixture.code("FO-A-$prefix")
        val fo2 = fixture.code("FO-B-$prefix")
        order.post<FulfillmentOrderResponse>(
            "/api/fulfillment-order",
            mapOf(
                "fulfillmentOrderCode" to fo1,
                "salesOrderCode" to so,
                "warehouseCode" to wh1,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 4))
            )
        )
        order.post<FulfillmentOrderResponse>(
            "/api/fulfillment-order",
            mapOf(
                "fulfillmentOrderCode" to fo2,
                "salesOrderCode" to so,
                "warehouseCode" to wh2,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 6))
            )
        )

        // Each warehouse locks its own qty
        val inv1 = inventory.get<InventoryResponse>("/api/inventory/$wh1/$sku")
        val inv2 = inventory.get<InventoryResponse>("/api/inventory/$wh2/$sku")
        assertThat(inv1.lockedQty).isEqualTo(4)
        assertThat(inv2.lockedQty).isEqualTo(6)

        val soAfter = order.get<SalesOrderResponse>("/api/sales-order/code/$so")
        assertThat(soAfter.status).isEqualTo("FULFILLING")

        val fulfillments = order.getList<FulfillmentOrderResponse>("/api/fulfillment-order/by-order/$so")
        assertThat(fulfillments).hasSize(2)
    }

    @Test
    fun `cannot cancel packed fulfillment with code 2006`() {
        val prefix = "OrdPackedCancel"
        val sku = fixture.createSku(prefix)
        val platformSku = fixture.createOnSaleGoods(prefix, sku)
        val wh = fixture.createWarehouse(prefix)
        fixture.seedStock(wh, sku, 100, prefix)
        val so = fixture.createSalesOrder(prefix, listOf(Triple(platformSku, 5, 100)))

        order.put<SalesOrderResponse>("/api/sales-order/code/$so/confirm")
        val fo = fixture.code("FO-$prefix")
        order.post<FulfillmentOrderResponse>(
            "/api/fulfillment-order",
            mapOf(
                "fulfillmentOrderCode" to fo,
                "salesOrderCode" to so,
                "warehouseCode" to wh,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 5))
            )
        )

        val pkg = fixture.code("PKG-$prefix")
        order.post<PackageResponse>(
            "/api/package",
            mapOf(
                "packageCode" to pkg,
                "fulfillmentOrderCode" to fo,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 5))
            )
        )
        order.put<PackageResponse>("/api/package/code/$pkg/pack")

        // All packages PACKED → fulfillment = PACKED → cannot cancel
        val foAfter = order.get<FulfillmentOrderResponse>("/api/fulfillment-order/code/$fo")
        assertThat(foAfter.status).isEqualTo("PACKED")

        assertErrorCode(BusinessException.FULFILLMENT_STATUS_INVALID) {
            order.put<FulfillmentOrderResponse>("/api/fulfillment-order/code/$fo/cancel")
        }
    }

    @Test
    fun `pick advances PENDING fulfillment to PICKING`() {
        val prefix = "OrdPick"
        val sku = fixture.createSku(prefix)
        val platformSku = fixture.createOnSaleGoods(prefix, sku)
        val wh = fixture.createWarehouse(prefix)
        fixture.seedStock(wh, sku, 50, prefix)
        val so = fixture.createSalesOrder(prefix, listOf(Triple(platformSku, 3, 100)))

        order.put<SalesOrderResponse>("/api/sales-order/code/$so/confirm")
        val fo = fixture.code("FO-$prefix")
        order.post<FulfillmentOrderResponse>(
            "/api/fulfillment-order",
            mapOf(
                "fulfillmentOrderCode" to fo,
                "salesOrderCode" to so,
                "warehouseCode" to wh,
                "items" to listOf(mapOf("skuCode" to sku, "quantity" to 3))
            )
        )

        val picked = order.put<FulfillmentOrderResponse>("/api/fulfillment-order/code/$fo/pick")
        assertThat(picked.status).isEqualTo("PICKING")
    }

    @Test
    fun `confirming non-PENDING sales order fails with code 2003`() {
        val prefix = "OrdBadConfirm"
        val sku = fixture.createSku(prefix)
        val platformSku = fixture.createOnSaleGoods(prefix, sku)
        val so = fixture.createSalesOrder(prefix, listOf(Triple(platformSku, 1, 100)))

        order.put<SalesOrderResponse>("/api/sales-order/code/$so/confirm")
        // Already CONFIRMED — confirm again should fail
        assertErrorCode(BusinessException.SALES_ORDER_STATUS_INVALID) {
            order.put<SalesOrderResponse>("/api/sales-order/code/$so/confirm")
        }
    }
}
