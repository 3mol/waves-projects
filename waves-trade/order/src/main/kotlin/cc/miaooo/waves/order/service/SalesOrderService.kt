package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SalesOrderAbnormalReason
import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.SalesOrderCancelled
import cc.miaooo.waves.common.event.SalesOrderCancelledPayload
import cc.miaooo.waves.common.event.SalesOrderReceivableRequested
import cc.miaooo.waves.common.event.SalesOrderSkuMissing
import cc.miaooo.waves.common.event.SalesOrderSkuMissingPayload
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.order.dto.CreateSalesOrderRequest
import cc.miaooo.waves.order.dto.SalesOrderItemResponse
import cc.miaooo.waves.order.dto.SalesOrderResponse
import cc.miaooo.waves.order.entity.SalesOrder
import cc.miaooo.waves.order.entity.SalesOrderItem
import cc.miaooo.waves.order.repository.SalesOrderRepository
import feign.FeignException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDateTime

@Service
@Transactional
class SalesOrderService protected constructor(
    private val salesOrderRepository: SalesOrderRepository,
    private val goodsFeignClient: GoodsFeignClient,
    private val fulfillmentOrderServiceSupplier: () -> FulfillmentOrderService,
    private val eventPublisher: EventPublisher,
) {
    /**
     * Spring AOT / GraalVM Native 下 `@Lazy` 与 `@Transactional` 叠加会触发 CGLIB `setCallbacks` 类型转换异常，
     * 使用 [ObjectProvider] 延迟解析循环依赖，避免生成额外的懒加载 CGLIB 代理。
     */
    @Autowired
    constructor(
        salesOrderRepository: SalesOrderRepository,
        goodsFeignClient: GoodsFeignClient,
        fulfillmentOrderServiceProvider: ObjectProvider<FulfillmentOrderService>,
        eventPublisher: EventPublisher,
    ) : this(
        salesOrderRepository = salesOrderRepository,
        goodsFeignClient = goodsFeignClient,
        fulfillmentOrderServiceSupplier = { fulfillmentOrderServiceProvider.getObject() },
        eventPublisher = eventPublisher,
    )

    constructor(
        salesOrderRepository: SalesOrderRepository,
        goodsFeignClient: GoodsFeignClient,
        fulfillmentOrderService: FulfillmentOrderService,
        eventPublisher: EventPublisher,
    ) : this(
        salesOrderRepository = salesOrderRepository,
        goodsFeignClient = goodsFeignClient,
        fulfillmentOrderServiceSupplier = { fulfillmentOrderService },
        eventPublisher = eventPublisher,
    )

    private val fulfillmentOrderService: FulfillmentOrderService
        get() = fulfillmentOrderServiceSupplier()

    private val log = LoggerFactory.getLogger(SalesOrderService::class.java)

    fun create(request: CreateSalesOrderRequest): SalesOrderResponse {
        // 快速失败：编码已存在时不必再调 goods 解析平台 SKU。
        // 并发窗口（检查后、落库前另一请求抢先插入同码订单）由 saveIfAbsent 兜底关闭（#23）。
        if (salesOrderRepository.existsByCode(request.salesOrderCode)) {
            throw BusinessException(
                BusinessException.SALES_ORDER_CODE_DUPLICATE,
                "销售订单编码已存在: ${request.salesOrderCode}"
            )
        }

        val order = buildOrder(request)
        val saved = salesOrderRepository.saveIfAbsent(order)
        if (saved !== order) {
            // saveIfAbsent 返回了他人已落库的同码订单——并发重复创建，判为冲突
            throw BusinessException(
                BusinessException.SALES_ORDER_CODE_DUPLICATE,
                "销售订单编码已存在: ${request.salesOrderCode}"
            )
        }
        return toResponse(saved)
    }

    /**
     * 幂等创建：若 `salesOrderCode` 已存在直接返回现有订单，否则创建。
     *
     * 专供 [cc.miaooo.waves.order.consumer.PlatformOrderConsumer] 使用——Kafka 重投递
     * 同一条 `PlatformOrderReceived` 事件不会重复创建订单。
     *
     * REST API 仍走 [create]（保留重复编码抛 `SALES_ORDER_CODE_DUPLICATE` 的语义），
     * 此方法不暴露为 HTTP 端点。
     *
     * 并发语义（#23）：编码是否存在的检查与落库由仓储 saveIfAbsent 原子完成——
     * rebalance 后两条同码消息并发到达时，仅一条完成创建，另一条拿到已存在订单返回。
     */
    fun createIfAbsent(request: CreateSalesOrderRequest): SalesOrderResponse {
        // 快路径：绝大多数重投递在此返回，不再触发 Feign 校验
        findByCode(request.salesOrderCode)?.let { return toResponse(it) }
        val normalizedShopCode = request.shopCode.trim().uppercase()
        val resolution = resolvePlatformSkusLenient(
            shopCode = normalizedShopCode,
            platformSkus = request.items.map { it.platformSku }.toSet(),
            salesPlatform = request.salesPlatform,
        )
        val hasMissing = resolution.missingSkus.isNotEmpty()
        val order = SalesOrder().apply {
            salesOrderCode = request.salesOrderCode
            platformOrderNo = request.platformOrderNo
            shopCode = normalizedShopCode
            salesPlatform = request.salesPlatform
            status = if (hasMissing) SalesOrderStatus.ABNORMAL else SalesOrderStatus.PENDING
            abnormalReason = if (hasMissing) SalesOrderAbnormalReason.SKU_UNMATCHED else null
            abnormalDetail = if (hasMissing) {
                "未匹配平台SKU: ${resolution.missingSkus.sorted().joinToString(", ")}"
            } else {
                null
            }
            items = request.items.map {
                SalesOrderItem(
                    platformSku = it.platformSku,
                    productSku = resolution.resolved[it.platformSku] ?: "",
                    quantity = it.quantity,
                    unitPrice = it.unitPrice,
                )
            }.toMutableList()
            totalAmount = request.items.fold(BigDecimal.ZERO) { acc, i ->
                acc + i.unitPrice.multiply(BigDecimal(i.quantity))
            }
        }
        val saved = salesOrderRepository.saveIfAbsent(order)
        if (saved === order && hasMissing) {
            publishSkuMissing(saved, resolution.missingSkus.sorted())
        }
        return toResponse(saved)
    }

    /**
     * 消费 `GoodsListingChanged`（ON_SALE 且已关联 `relatedSkuCode`），
     * 批量回填本店 `ABNORMAL(SKU_UNMATCHED)` 订单并整单补齐后自动转正为 `PENDING`。
     */
    fun handleGoodsListingAvailable(
        shopCode: String,
        platformSku: String,
        relatedSkuCode: String,
    ): Int {
        val normalizedShop = shopCode.trim().uppercase()
        val normalizedPlatformSku = platformSku.trim()
        val normalizedProductSku = relatedSkuCode.trim()
        if (normalizedShop.isEmpty() || normalizedPlatformSku.isEmpty() || normalizedProductSku.isEmpty()) {
            return 0
        }
        val abnormalOrders = salesOrderRepository.findByShopCodeAndStatus(normalizedShop, SalesOrderStatus.ABNORMAL)
            .filter { it.abnormalReason == SalesOrderAbnormalReason.SKU_UNMATCHED }
        var unlockedCount = 0
        for (order in abnormalOrders) {
            var changed = false
            for (item in order.items) {
                if (item.platformSku == normalizedPlatformSku && item.productSku.isBlank()) {
                    item.productSku = normalizedProductSku
                    changed = true
                }
            }
            if (!changed) continue
            val remainingMissing = order.items.filter { it.productSku.isBlank() }.map { it.platformSku }.distinct().sorted()
            if (remainingMissing.isEmpty()) {
                order.status = SalesOrderStatus.PENDING
                order.abnormalReason = null
                order.abnormalDetail = null
                unlockedCount++
            } else {
                order.abnormalDetail = "未匹配平台SKU: ${remainingMissing.joinToString(", ")}"
            }
            salesOrderRepository.save(order)
        }
        return unlockedCount
    }

    /**
     * 手工兜底：重新向 goods 服务校验 `ABNORMAL(SKU_UNMATCHED)` 订单商品并尝试转正为 `PENDING`。
     */
    fun retryMatch(code: String): SalesOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.SALES_ORDER_NOT_FOUND, "销售订单不存在: $code")
        if (order.status != SalesOrderStatus.ABNORMAL) {
            throw BusinessException(
                BusinessException.SALES_ORDER_STATUS_INVALID,
                "仅ABNORMAL状态订单可重新匹配商品，当前状态: ${order.status}",
            )
        }
        val missingInput = order.items.filter { it.productSku.isBlank() }.map { it.platformSku }.toSet()
        val resolution = resolvePlatformSkusLenient(order.shopCode, missingInput, order.salesPlatform)
        for (item in order.items) {
            if (item.productSku.isBlank()) {
                resolution.resolved[item.platformSku]?.let { item.productSku = it }
            }
        }
        val remaining = order.items.filter { it.productSku.isBlank() }.map { it.platformSku }.distinct().sorted()
        if (remaining.isEmpty()) {
            order.status = SalesOrderStatus.PENDING
            order.abnormalReason = null
            order.abnormalDetail = null
        } else {
            order.abnormalReason = SalesOrderAbnormalReason.SKU_UNMATCHED
            order.abnormalDetail = "未匹配平台SKU: ${remaining.joinToString(", ")}"
        }
        return toResponse(salesOrderRepository.save(order))
    }

    private data class SkuResolution(
        val resolved: Map<String, String>,
        val missingSkus: Set<String>,
    )

    private fun resolvePlatformSkusLenient(
        shopCode: String,
        platformSkus: Set<String>,
        salesPlatform: SalesPlatform,
    ): SkuResolution {
        if (platformSkus.isEmpty()) return SkuResolution(emptyMap(), emptySet())
        return try {
            val shopGoods = goodsFeignClient.listGoodsByShop(shopCode, SalesStatus.ON_SALE).unwrapOrThrow()
                .filter { it.salesStatus == SalesStatus.ON_SALE }
                .associateBy { it.platformSku }
            val resolved = mutableMapOf<String, String>()
            val missing = mutableSetOf<String>()
            for (sku in platformSkus) {
                val g = shopGoods[sku]
                if (g == null || g.relatedSkuCode.isNullOrBlank()) {
                    missing.add(sku)
                    continue
                }
                if (g.shopCode.isNotBlank() && !g.shopCode.equals(shopCode, ignoreCase = true)) {
                    throw BusinessException(
                        BusinessException.SALES_ORDER_SHOP_MISMATCH,
                        "平台SKU与订单店铺($shopCode)不匹配: $sku",
                    )
                }
                if (g.salesPlatform.isNotBlank() && !g.salesPlatform.equals(salesPlatform.name, ignoreCase = true)) {
                    throw BusinessException(
                        BusinessException.SALES_ORDER_PLATFORM_MISMATCH,
                        "平台SKU与订单销售平台(${salesPlatform.name})不匹配: $sku",
                    )
                }
                resolved[sku] = g.relatedSkuCode!!
            }
            SkuResolution(resolved, missing)
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.GOODS_UNAVAILABLE,
                "调用 goods 服务校验平台SKU失败: ${e.message}",
            )
        }
    }

    private fun publishSkuMissing(order: SalesOrder, missingSkus: List<String>) {
        val event = SalesOrderSkuMissing(
            aggregateId = "${order.shopCode}:${order.salesOrderCode}",
            payload = SalesOrderSkuMissingPayload(
                salesOrderCode = order.salesOrderCode,
                platformOrderNo = order.platformOrderNo,
                salesPlatform = order.salesPlatform,
                shopCode = order.shopCode,
                missingPlatformSkus = missingSkus,
            ),
        )
        if (eventPublisher.isTransactional) {
            eventPublisher.publish(event)
        } else {
            runCatching { eventPublisher.publish(event) }
                .onFailure { log.warn("发布 SalesOrderSkuMissing 失败: SO={}, {}", order.salesOrderCode, it.message) }
        }
    }

    private fun buildOrder(request: CreateSalesOrderRequest): SalesOrder {
        val normalizedShopCode = request.shopCode.trim().uppercase()
        val platformToProduct = resolvePlatformSkus(
            normalizedShopCode,
            request.items.map { it.platformSku }.toSet(),
            request.salesPlatform,
        )

        return SalesOrder().apply {
            salesOrderCode = request.salesOrderCode
            platformOrderNo = request.platformOrderNo
            shopCode = normalizedShopCode
            salesPlatform = request.salesPlatform
            status = SalesOrderStatus.PENDING
            items = request.items.map {
                SalesOrderItem(
                    platformSku = it.platformSku,
                    productSku = platformToProduct[it.platformSku] ?: "",
                    quantity = it.quantity,
                    unitPrice = it.unitPrice
                )
            }.toMutableList()
            totalAmount = request.items.fold(BigDecimal.ZERO) { acc, i ->
                acc + i.unitPrice.multiply(BigDecimal(i.quantity))
            }
        }
    }

    fun getByCode(code: String): SalesOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.SALES_ORDER_NOT_FOUND, "销售订单不存在: $code")
        return toResponse(order)
    }

    fun list(
        pageable: Pageable,
        statuses: List<SalesOrderStatus>? = null,
        shopCode: String? = null,
    ): PageResponse<SalesOrderResponse> {
        val page = salesOrderRepository.findByFilter(shopCode, statuses, pageable)
        return page.toResponse(::toResponse)
    }

    fun stats(): StatusStatsResponse {
        val byStatus = SalesOrderStatus.entries.associate {
            it.name to salesOrderRepository.countByStatus(it)
        }
        return StatusStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
        )
    }

    fun confirm(code: String): SalesOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.SALES_ORDER_NOT_FOUND, "销售订单不存在: $code")
        if (order.status != SalesOrderStatus.PENDING) {
            throw BusinessException(
                BusinessException.SALES_ORDER_STATUS_INVALID,
                "仅PENDING状态可确认，当前状态: ${order.status}"
            )
        }
        order.status = SalesOrderStatus.CONFIRMED
        return toResponse(order)
    }

    fun cancel(code: String): SalesOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.SALES_ORDER_NOT_FOUND, "销售订单不存在: $code")
        if (order.status == SalesOrderStatus.SHIPPED ||
            order.status == SalesOrderStatus.COMPLETED ||
            order.status == SalesOrderStatus.CANCELLED
        ) {
            throw BusinessException(
                BusinessException.SALES_ORDER_STATUS_INVALID,
                "当前状态不可取消: ${order.status}"
            )
        }
        val fulfillments = fulfillmentOrderService.findBySalesOrderCode(code)
        // 含已发货（SHIPPED）履约单的订单禁止整单取消：已发货部分的应收不能随之丢弃，需走逆向流程
        if (fulfillments.any { it.status == cc.miaooo.waves.common.enum.FulfillmentStatus.SHIPPED }) {
            throw BusinessException(
                BusinessException.SALES_ORDER_HAS_SHIPPED_FULFILLMENT,
                "销售订单存在已发货（SHIPPED）履约单，禁止整单取消: $code"
            )
        }
        // Cascade-cancel any non-shipped fulfillments (releases locked stock)
        fulfillments
            .filter { it.status != cc.miaooo.waves.common.enum.FulfillmentStatus.SHIPPED &&
                it.status != cc.miaooo.waves.common.enum.FulfillmentStatus.CANCELLED }
            .forEach { fulfillmentOrderService.cancel(it.fulfillmentOrderCode) }

        order.status = SalesOrderStatus.CANCELLED
        publishOrderCancelled(order)
        return toResponse(order)
    }

    private fun publishOrderCancelled(order: SalesOrder) {
        val event = SalesOrderCancelled(
            aggregateId = "${order.shopCode}:${order.salesOrderCode}",
            payload = SalesOrderCancelledPayload(
                salesOrderCode = order.salesOrderCode,
                platformOrderNo = order.platformOrderNo,
                salesPlatform = order.salesPlatform,
                shopCode = order.shopCode,
                reason = null,
                cancelledAt = LocalDateTime.now(),
            ),
        )
        if (eventPublisher.isTransactional) {
            eventPublisher.publish(event)
        } else {
            runCatching { eventPublisher.publish(event) }
                .onFailure { log.warn("发布 SalesOrderCancelled 失败: SO={}, {}", order.salesOrderCode, it.message) }
        }
    }

    fun findByCode(code: String): SalesOrder? = salesOrderRepository.findByCode(code)

    /** Recompute SO status based on its fulfillments' statuses. Called by FulfillmentOrderService. */
    fun refreshStatus(code: String) {
        val order = findByCode(code) ?: return
        val fulfillments = fulfillmentOrderService.findBySalesOrderCode(code)
        if (fulfillments.isEmpty()) return
        val previousStatus = order.status
        val hasShipped = fulfillments.any { it.status == cc.miaooo.waves.common.enum.FulfillmentStatus.SHIPPED }
        val onlyShippedOrCancelled = fulfillments.all {
            it.status == cc.miaooo.waves.common.enum.FulfillmentStatus.SHIPPED ||
                it.status == cc.miaooo.waves.common.enum.FulfillmentStatus.CANCELLED
        }
        if (hasShipped && onlyShippedOrCancelled) {
            // 全部发齐，或「已发货 + 其余全部取消」的多仓拆单场景 → 视为发齐（触发应收）
            order.status = SalesOrderStatus.SHIPPED
        } else if (fulfillments.any {
                it.status == cc.miaooo.waves.common.enum.FulfillmentStatus.PENDING ||
                it.status == cc.miaooo.waves.common.enum.FulfillmentStatus.PICKING ||
                it.status == cc.miaooo.waves.common.enum.FulfillmentStatus.PACKED
            }) {
            order.status = SalesOrderStatus.FULFILLING
        } else if (fulfillments.none {
                it.status != cc.miaooo.waves.common.enum.FulfillmentStatus.CANCELLED
            }) {
            // All fulfilments cancelled — revert to CONFIRMED so a new fulfilment can be created
            order.status = SalesOrderStatus.CONFIRMED
        }

        // Fire settlement item when transitioning into SHIPPED
        if (previousStatus != SalesOrderStatus.SHIPPED && order.status == SalesOrderStatus.SHIPPED) {
            generateReceivableItem(order)
        }
    }

    private fun generateReceivableItem(order: SalesOrder) {
        val payload = SettlementItemPayload(
            itemCode = "SI-SO-${order.salesOrderCode}",
            direction = SettlementDirection.RECEIVABLE,
            counterpartyType = CounterpartyType.CUSTOMER,
            counterpartyCode = order.platformOrderNo,
            sourceType = SettlementSourceType.SALES_ORDER,
            sourceCode = order.salesOrderCode,
            amount = order.totalAmount,
            remark = "销售订单发货自动生成应收: ${order.salesOrderCode}",
        )
        val event = SalesOrderReceivableRequested(order.salesOrderCode, payload)
        if (eventPublisher.isTransactional) {
            eventPublisher.publish(event)
        } else {
            try {
                eventPublisher.publish(event)
            } catch (e: Exception) {
                log.warn("发布销售订单应收事件失败（不影响主流程）: SO=${order.salesOrderCode}, ${e.message}")
            }
        }
    }

    /**
     * 按店铺精确查询在售商品刊登，校验存在性、在售态、店铺一致、平台一致，并解析出产品 SKU（relatedSkuCode）。
     */
    private fun resolvePlatformSkus(
        shopCode: String,
        platformSkus: Set<String>,
        salesPlatform: SalesPlatform,
    ): Map<String, String> {
        if (platformSkus.isEmpty()) return emptyMap()
        return try {
            val shopGoods = goodsFeignClient.listGoodsByShop(shopCode, SalesStatus.ON_SALE).unwrapOrThrow()
                .filter { it.salesStatus == SalesStatus.ON_SALE }
                .associateBy { it.platformSku }
            val missing = platformSkus - shopGoods.keys
            if (missing.isNotEmpty()) {
                throw BusinessException(
                    BusinessException.GOODS_NOT_FOUND,
                    "店铺 $shopCode 下平台SKU不存在或未在售: ${missing.joinToString(", ")}",
                )
            }
            val shopMismatched = platformSkus.filter { sku ->
                val goodsShop = shopGoods[sku]?.shopCode.orEmpty()
                goodsShop.isNotBlank() && !goodsShop.equals(shopCode, ignoreCase = true)
            }
            if (shopMismatched.isNotEmpty()) {
                throw BusinessException(
                    BusinessException.SALES_ORDER_SHOP_MISMATCH,
                    "平台SKU与订单店铺($shopCode)不匹配: ${shopMismatched.joinToString(", ")}",
                )
            }
            val mismatched = platformSkus.filter { sku ->
                val goodsPlatform = shopGoods[sku]?.salesPlatform.orEmpty()
                goodsPlatform.isNotBlank() && !goodsPlatform.equals(salesPlatform.name, ignoreCase = true)
            }
            if (mismatched.isNotEmpty()) {
                throw BusinessException(
                    BusinessException.SALES_ORDER_PLATFORM_MISMATCH,
                    "平台SKU与订单销售平台(${salesPlatform.name})不匹配: ${mismatched.joinToString(", ")}",
                )
            }
            val unresolved = platformSkus.filter { shopGoods[it]?.relatedSkuCode.isNullOrBlank() }
            if (unresolved.isNotEmpty()) {
                throw BusinessException(
                    BusinessException.GOODS_ON_SALE_REQUIRES_SKU,
                    "平台SKU未关联产品SKU: ${unresolved.joinToString(", ")}",
                )
            }
            platformSkus.associateWith { shopGoods[it]!!.relatedSkuCode!! }
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.GOODS_UNAVAILABLE,
                "调用 goods 服务校验平台SKU失败: ${e.message}",
            )
        }
    }

    fun toResponse(order: SalesOrder): SalesOrderResponse {
        return SalesOrderResponse(
            id = order.id,
            salesOrderCode = order.salesOrderCode,
            platformOrderNo = order.platformOrderNo,
            shopCode = order.shopCode,
            salesPlatform = order.salesPlatform,
            status = order.status,
            abnormalReason = order.abnormalReason,
            abnormalDetail = order.abnormalDetail,
            totalAmount = order.totalAmount,
            items = order.items.map {
                SalesOrderItemResponse(
                    platformSku = it.platformSku,
                    productSku = it.productSku,
                    quantity = it.quantity,
                    unitPrice = it.unitPrice,
                )
            },
            createdAt = order.createdAt,
            updatedAt = order.updatedAt,
        )
    }
}
