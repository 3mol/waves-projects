package cc.miaooo.waves.test.common

import java.math.BigDecimal

/** Service base URLs. Override via system property if running non-default ports. */
object ServiceUrls {
    val GATEWAY: String = System.getProperty("gateway.url", "http://localhost:8080")
    val GOODS: String = System.getProperty("goods.url", "http://localhost:8081")
    val INVENTORY: String = System.getProperty("inventory.url", "http://localhost:8086")
    val PURCHASE: String = System.getProperty("purchase.url", "http://localhost:8085")
    val ORDER: String = System.getProperty("order.url", "http://localhost:8082")
    val LOGISTICS: String = System.getProperty("logistics.url", "http://localhost:8088")
    val SETTLEMENT: String = System.getProperty("settlement.url", "http://localhost:8083")
    val TRANSFER: String = System.getProperty("transfer.url", "http://localhost:8087")
}

/** Shared fixture factory. Each helper uses a unique prefix so tests are independent.
 * Codes are namespaced by a run-id suffix so re-running tests against persistent
 * in-memory services doesn't collide on uniqueness constraints. */
class TestFixture(
    private val goods: TestClient = TestClient(ServiceUrls.GOODS),
    private val inventory: TestClient = TestClient(ServiceUrls.INVENTORY),
    private val purchase: TestClient = TestClient(ServiceUrls.PURCHASE),
    private val order: TestClient = TestClient(ServiceUrls.ORDER),
    private val logistics: TestClient = TestClient(ServiceUrls.LOGISTICS),
    private val settlement: TestClient = TestClient(ServiceUrls.SETTLEMENT),
    private val transfer: TestClient = TestClient(ServiceUrls.TRANSFER)
) {
    private val runId: String = System.currentTimeMillis().toString(36) +
        (1..4).map { ('a'..'z').random() }.joinToString("")

    /** Build a unique code for this test run. Exposed so tests can reuse the same
     *  suffix for cross-referenced document codes (PO→RO→IB-RO). */
    fun code(prefix: String): String = "$prefix-$runId"

    /**
     * Create a full product hierarchy (category + SPU + SKU) and return the SKU code.
     */
    fun createSku(prefix: String): String {
        val categoryCode = "CAT-${code(prefix)}"
        val spuCode = "SPU-${code(prefix)}"
        val skuCode = "SKU-${code(prefix)}"

        goods.post<Map<String, Any>>(
            "/api/category",
            mapOf("code" to categoryCode, "name" to "测试分类-$prefix")
        )
        goods.post<Map<String, Any>>(
            "/api/spu",
            mapOf(
                "spuCode" to spuCode,
                "name" to "测试SPU-$prefix",
                "categoryCode" to categoryCode,
                "brand" to "TestBrand"
            )
        )
        goods.post<Map<String, Any>>(
            "/api/sku/single",
            mapOf(
                "spuCode" to spuCode,
                "skuCode" to skuCode,
                "name" to "测试SKU-$prefix",
                "price" to 100,
                "attributes" to emptyList<String>()
            )
        )
        return skuCode
    }

    fun createWarehouse(prefix: String, name: String = prefix): String {
        val whCode = "WH-${code(prefix)}"
        inventory.post<Map<String, Any>>(
            "/api/warehouse",
            mapOf("code" to whCode, "name" to name, "address" to "测试地址", "type" to "SELF_OWNED")
        )
        return whCode
    }

    fun createSupplier(prefix: String): String {
        val supplierCode = "SUP-${code(prefix)}"
        purchase.post<Map<String, Any>>(
            "/api/supplier",
            mapOf(
                "code" to supplierCode,
                "name" to "测试供应商-$supplierCode",
                "contactName" to "联系人",
                "contactPhone" to "13800138000"
            )
        )
        return supplierCode
    }

    /**
     * Seed stock via a MANUAL inbound order and confirm it.
     */
    fun seedStock(warehouseCode: String, skuCode: String, quantity: Int, tag: String) {
        // skuCode 本身已带 runId 后缀，附加进去防止同 tag 多次 seed 撞码
        val ibCode = "IB-SEED-${code(tag)}-$skuCode"
        inventory.post<Map<String, Any>>(
            "/api/inbound-order",
            mapOf(
                "inboundOrderCode" to ibCode,
                "warehouseCode" to warehouseCode,
                "sourceType" to "MANUAL",
                "sourceCode" to "SEED-${code(tag)}-$skuCode",
                "items" to listOf(mapOf("skuCode" to skuCode, "quantity" to quantity))
            )
        )
        inventory.put<Map<String, Any>>("/api/inbound-order/code/$ibCode/confirm")
    }

    /**
     * Create a sales order (PENDING). Returns the sales-order code.
     */
    fun createSalesOrder(prefix: String, items: List<Triple<String, Int, Int>>): String {
        val soCode = code("SO-$prefix")
        order.post<Map<String, Any>>(
            "/api/sales-order",
            mapOf(
                "salesOrderCode" to soCode,
                "platformOrderNo" to "TEST-$prefix",
                "salesPlatform" to "INDEPENDENT",
                "items" to items.map { (sku, qty, price) ->
                    mapOf("skuCode" to sku, "quantity" to qty, "unitPrice" to BigDecimal(price))
                }
            )
        )
        return soCode
    }

    /**
     * Create a logistics channel with the given supported attributes. Returns the channel code.
     */
    fun createChannel(prefix: String, attrs: List<String> = emptyList(), carrier: String = "YTO"): String {
        val channelCode = "CH-${code(prefix)}"
        logistics.post<Map<String, Any>>(
            "/api/logistics-channel",
            mapOf(
                "code" to channelCode,
                "name" to "测试渠道-$prefix",
                "carrier" to carrier,
                "type" to "INTERNATIONAL_EXPRESS",
                "supportedLogisticsAttributes" to attrs,
                "enabled" to true
            )
        )
        return channelCode
    }

    /**
     * Create a freight template (first 0.5kg = 80, additional 0.5kg = 25 by default).
     */
    fun createFreightTemplate(prefix: String, channelCode: String, zone: String = "北美"): String {
        val templateCode = "FT-${code(prefix)}"
        logistics.post<Map<String, Any>>(
            "/api/freight-template",
            mapOf(
                "code" to templateCode,
                "channelCode" to channelCode,
                "destinationZone" to zone,
                "firstWeight" to BigDecimal("0.5"),
                "firstWeightPrice" to BigDecimal("80"),
                "additionalWeight" to BigDecimal("0.5"),
                "additionalWeightPrice" to BigDecimal("25")
            )
        )
        return templateCode
    }

    /**
     * Create a settlement order (PAYABLE by default). Returns the settlement order code.
     */
    fun createSettlementOrder(
        prefix: String,
        direction: String = "PAYABLE",
        counterpartyType: String = "SUPPLIER",
        counterpartyCode: String,
        periodStart: java.time.LocalDate = java.time.LocalDate.now().withDayOfMonth(1),
        periodEnd: java.time.LocalDate = java.time.LocalDate.now()
    ): String {
        val code = "SO-STL-${code(prefix)}"
        settlement.post<Map<String, Any>>(
            "/api/settlement-order",
            mapOf(
                "settlementOrderCode" to code,
                "direction" to direction,
                "counterpartyType" to counterpartyType,
                "counterpartyCode" to counterpartyCode,
                "counterpartyName" to "测试对象-$prefix",
                "periodStart" to periodStart.toString(),
                "periodEnd" to periodEnd.toString(),
                "remark" to "测试结算单-$prefix"
            )
        )
        return code
    }

    /**
     * Register a payment against the given settlement order code. Returns the payment code.
     */
    fun createPayment(
        prefix: String,
        settlementOrderCode: String,
        amount: java.math.BigDecimal,
        direction: String = "PAYMENT"
    ): String {
        val code = "PAY-${code(prefix)}"
        settlement.post<Map<String, Any>>(
            "/api/payment",
            mapOf(
                "paymentCode" to code,
                "settlementOrderCode" to settlementOrderCode,
                "direction" to direction,
                "amount" to amount,
                "paidAt" to java.time.LocalDateTime.now().toString(),
                "channel" to "BANK_TRANSFER",
                "voucherNo" to "BK-${code(prefix)}",
                "remark" to "测试付款-$prefix"
            )
        )
        return code
    }

    /**
     * Create a transfer order (DRAFT). Returns the transfer order code.
     */
    fun createTransfer(
        prefix: String,
        fromWarehouseCode: String,
        toWarehouseCode: String,
        items: List<Pair<String, Int>>
    ): String {
        val toCode = "TO-${code(prefix)}"
        // confirm 必须命中计划：为每张调拨单配套创建已提交计划（额度=明细量，目的仓=toWarehouseCode）
        val planCode = "TP-${code(prefix)}"
        transfer.post<Map<String, Any>>("/api/transfer-plan", mapOf("transferPlanCode" to planCode))
        transfer.post<Map<String, Any>>(
            "/api/transfer-plan/code/$planCode/quota-batches",
            mapOf(
                "importTaskCode" to "IMP-${code(prefix)}",
                "lines" to items.map { (sku, qty) ->
                    mapOf("toWarehouseCode" to toWarehouseCode, "skuCode" to sku, "quantity" to qty)
                }
            )
        )
        transfer.put<Map<String, Any>>("/api/transfer-plan/code/$planCode/submit")
        transfer.post<Map<String, Any>>(
            "/api/transfer-order",
            mapOf(
                "transferOrderCode" to toCode,
                "transferPlanCode" to planCode,
                "fromWarehouseCode" to fromWarehouseCode,
                "toWarehouseCode" to toWarehouseCode,
                "items" to items.map { (sku, qty) ->
                    mapOf("skuCode" to sku, "quantity" to qty)
                }
            )
        )
        return toCode
    }

    /**
     * Add a box to a transfer order. Returns the box code.
     */
    /**
     * Create a transfer fulfillment from confirmed orders (same destination warehouse). Returns the fulfillment code.
     */
    fun createFulfillment(prefix: String, memberOrderCodes: List<String>): String {
        val tfCode = "TF-${code(prefix)}"
        transfer.post<Map<String, Any>>(
            "/api/transfer-fulfillment",
            mapOf(
                "fulfillmentCode" to tfCode,
                "memberOrderCodes" to memberOrderCodes
            )
        )
        return tfCode
    }

    /** 履约链：下发 → 装箱 → 装箱完成。返回箱号列表。 */
    fun packFulfillment(
        fulfillmentCode: String,
        boxes: List<Triple<String, List<Pair<String, Int>>, String?>>
    ): List<String> {
        transfer.put<Map<String, Any>>("/api/transfer-fulfillment/code/$fulfillmentCode/dispatch-to-warehouse")
        val boxCodes = boxes.map { (prefix, items, packFor) ->
            val boxCode = "BOX-${code(prefix)}"
            transfer.post<Map<String, Any>>(
                "/api/transfer-fulfillment/code/$fulfillmentCode/boxes",
                mapOf(
                    "boxCode" to boxCode,
                    "items" to items.map { (sku, qty) -> mapOf("skuCode" to sku, "quantity" to qty) },
                    "packForOrderCode" to packFor
                )
            )
            boxCode
        }
        transfer.put<Map<String, Any>>("/api/transfer-fulfillment/code/$fulfillmentCode/complete-packing")
        return boxCodes
    }

    /**
     * Dispatch boxes. Returns the shipment code.
     */
    fun dispatch(
        fulfillmentCode: String,
        boxCodes: List<String>,
        channelCode: String,
        destinationCountry: String = "US",
        destinationZone: String = "北美"
    ): String {
        val resp = transfer.post<Map<String, Any>>(
            "/api/transfer-fulfillment/code/$fulfillmentCode/dispatch",
            mapOf(
                "boxCodes" to boxCodes,
                "channelCode" to channelCode,
                "destinationCountry" to destinationCountry,
                "destinationZone" to destinationZone,
                "logisticsAttributes" to emptyList<String>()
            )
        )
        return resp["shipmentCode"] as String
    }
}
