package cc.miaooo.waves.test.common

import org.awaitility.Awaitility.await
import java.math.BigDecimal
import java.time.Duration

/**
 * Service base URLs. Override via system property if running non-default ports,
 * or set `-Duse.gateway=true` to route all domain calls through [GATEWAY].
 */
object ServiceUrls {
    val USE_GATEWAY: Boolean
        get() = System.getProperty("use.gateway", "false").equals("true", ignoreCase = true)

    val GATEWAY: String
        get() = System.getProperty("gateway.url", "http://localhost:8080").trimEnd('/')

    val TRADE: String
        get() = resolve("trade.url", "http://localhost:8094")

    val SUPPLY_CHAIN: String
        get() = resolve("supply-chain.url", "http://localhost:8095")

    val CONNECTOR: String
        get() = resolve("connector.url", "http://localhost:8090")

    val GOODS: String
        get() = resolve("goods.url", TRADE)

    val INVENTORY: String
        get() = resolve("inventory.url", SUPPLY_CHAIN)

    val PURCHASE: String
        get() = resolve("purchase.url", SUPPLY_CHAIN)

    val ORDER: String
        get() = resolve("order.url", TRADE)

    val LOGISTICS: String
        get() = resolve("logistics.url", SUPPLY_CHAIN)

    val SETTLEMENT: String
        get() = resolve("settlement.url", SUPPLY_CHAIN)

    val TRANSFER: String
        get() = resolve("transfer.url", SUPPLY_CHAIN)

    val TASK: String
        get() = resolve("task.url", "http://localhost:8091")

    val AUTH: String
        get() = resolve("auth.url", "http://localhost:8092")

    val BASE: String
        get() = resolve("base.url", "http://localhost:8084")

    val ORDER_SYNC: String
        get() = resolve("order-sync.url", CONNECTOR)

    val STATS: String
        get() = resolve("stats.url", "http://localhost:8089")

    private fun resolve(prop: String, default: String): String =
        if (USE_GATEWAY) GATEWAY else System.getProperty(prop, default).trimEnd('/')
}

/**
 * Shared fixture factory. Each helper uses a unique prefix so tests are independent.
 * Codes are namespaced by a run-id suffix so re-running tests against persistent
 * services doesn't collide on uniqueness constraints.
 */
class TestFixture(
    private val goods: TestClient = TestClient.forService(ServiceUrls.GOODS),
    private val inventory: TestClient = TestClient.forService(ServiceUrls.INVENTORY),
    private val purchase: TestClient = TestClient.forService(ServiceUrls.PURCHASE),
    private val order: TestClient = TestClient.forService(ServiceUrls.ORDER),
    private val logistics: TestClient = TestClient.forService(ServiceUrls.LOGISTICS),
    private val settlement: TestClient = TestClient.forService(ServiceUrls.SETTLEMENT),
    private val transfer: TestClient = TestClient.forService(ServiceUrls.TRANSFER),
    private val base: TestClient = TestClient.forService(ServiceUrls.BASE),
    private val orderSync: TestClient = TestClient.forService(ServiceUrls.ORDER_SYNC),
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

    fun createShop(prefix: String, salesPlatform: String = "AMAZON"): String {
        val shopCode = "SHOP-${code(prefix)}".uppercase()
        base.post<Map<String, Any>>(
            "/api/base/shops",
            mapOf(
                "shopCode" to shopCode,
                "shopName" to "测试店铺-$prefix",
                "salesPlatform" to salesPlatform,
            ),
        )
        return shopCode
    }

    /**
     * Create a platform Goods listing, link it to [relatedSkuCode], and transition it to ON_SALE.
     * Returns the generated `platformSku`.
     */
    fun createOnSaleGoods(
        prefix: String,
        relatedSkuCode: String,
        salesPlatform: String = "INDEPENDENT",
        shopCode: String = if (salesPlatform.equals("INDEPENDENT", ignoreCase = true)) {
            "WAVESSHOP"
        } else {
            createShop(prefix, salesPlatform)
        },
        platformSku: String = "PSKU-${code(prefix)}",
    ): String {
        val salesId = "SID-${code(prefix)}"
        val created = goods.post<GoodsResponse>(
            "/api/goods",
            mapOf(
                "shopCode" to shopCode,
                "platformSku" to platformSku,
                "salesId" to salesId,
                "name" to "测试商品-$prefix",
                "salesPlatform" to salesPlatform,
            ),
        )
        val goodsId = requireNotNull(created.id) { "GoodsResponse.id must not be null for $platformSku" }
        goods.put<GoodsResponse>(
            "/api/goods/$goodsId/link-sku",
            mapOf("relatedSkuCode" to relatedSkuCode)
        )
        goods.put<GoodsResponse>(
            "/api/goods/$goodsId/status",
            mapOf("salesStatus" to "ON_SALE")
        )
        return platformSku
    }

    fun createWarehouse(
        prefix: String,
        name: String = prefix,
        countryCode: String? = null,
        regionCode: String? = null,
    ): String {
        val whCode = "WH-${code(prefix)}"
        val payload = linkedMapOf<String, Any>(
            "code" to whCode,
            "name" to name,
            "address" to "测试地址",
            "type" to "SELF_OWNED",
        )
        if (!countryCode.isNullOrBlank()) payload["countryCode"] = countryCode
        if (!regionCode.isNullOrBlank()) payload["regionCode"] = regionCode
        inventory.post<Map<String, Any>>("/api/warehouse", payload)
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
     * Create a sales order (PENDING) using `platformSku` items. Returns the sales-order code.
     */
    fun createSalesOrder(
        prefix: String,
        items: List<Triple<String, Int, Int>>,
        salesPlatform: String = "INDEPENDENT",
        shopCode: String = if (salesPlatform.equals("INDEPENDENT", ignoreCase = true)) {
            "WAVESSHOP"
        } else {
            createShop(prefix, salesPlatform)
        },
    ): String {
        val soCode = code("SO-$prefix")
        order.post<Map<String, Any>>(
            "/api/sales-order",
            mapOf(
                "salesOrderCode" to soCode,
                "platformOrderNo" to "TEST-${code(prefix)}",
                "shopCode" to shopCode,
                "salesPlatform" to salesPlatform,
                "items" to items.map { (platformSku, qty, price) ->
                    mapOf("platformSku" to platformSku, "quantity" to qty, "unitPrice" to BigDecimal(price))
                },
            ),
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
        // 成员单挂接由 TransferFulfillmentCreated Kafka 事件异步回写，避免后续下发抢跑
        await()
            .atMost(Duration.ofSeconds(15))
            .pollInterval(Duration.ofMillis(100))
            .until {
                memberOrderCodes.all { orderCode ->
                    transfer.get<TransferOrderResponse>("/api/transfer-order/code/$orderCode").fulfillmentCode == tfCode
                }
            }
        return tfCode
    }

    /** 履约链：下发 → 等成员单 WAREHOUSE_PROCESSING → 装箱 → 装箱完成 → 等成员单 WAIT_TRANSPORT。返回箱号列表。 */
    fun packFulfillment(
        fulfillmentCode: String,
        boxes: List<Triple<String, List<Pair<String, Int>>, String?>>
    ): List<String> {
        val dispatched = transfer.put<Map<String, Any>>("/api/transfer-fulfillment/code/$fulfillmentCode/dispatch-to-warehouse")
        @Suppress("UNCHECKED_CAST")
        val memberOrderCodes = (dispatched["memberOrderCodes"] as? List<String>).orEmpty()
        if (memberOrderCodes.isNotEmpty()) {
            await()
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(100))
                .until {
                    memberOrderCodes.all { orderCode ->
                        transfer.get<TransferOrderResponse>("/api/transfer-order/code/$orderCode").status == "WAREHOUSE_PROCESSING"
                    }
                }
        }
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
        if (memberOrderCodes.isNotEmpty()) {
            await()
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(100))
                .until {
                    memberOrderCodes.all { orderCode ->
                        transfer.get<TransferOrderResponse>("/api/transfer-order/code/$orderCode").status == "WAIT_TRANSPORT"
                    }
                }
        }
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

    companion object {
        fun viaGateway(gateway: TestClient = TestClient.forService(ServiceUrls.GATEWAY)): TestFixture =
            TestFixture(
                goods = gateway,
                inventory = gateway,
                purchase = gateway,
                order = gateway,
                logistics = gateway,
                settlement = gateway,
                transfer = gateway,
                base = gateway,
                orderSync = gateway,
            )
    }
}
