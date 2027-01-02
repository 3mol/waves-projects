package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.common.enum.OutboundOrderStatus
import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.OutboundOrderItemDto
import cc.miaooo.waves.order.dto.CreateFulfillmentOrderRequest
import cc.miaooo.waves.order.dto.FulfillmentItemResponse
import cc.miaooo.waves.order.dto.FulfillmentOrderResponse
import cc.miaooo.waves.order.entity.FulfillmentItem
import cc.miaooo.waves.order.entity.FulfillmentOrder
import cc.miaooo.waves.order.repository.FulfillmentOrderRepository
import feign.FeignException
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.concurrent.ConcurrentHashMap

@Service
@Transactional
class FulfillmentOrderService(
    private val fulfillmentOrderRepository: FulfillmentOrderRepository,
    private val salesOrderService: SalesOrderService,
    private val inventoryFeignClient: InventoryFeignClient,
    private val packageService: PackageService
) {

    private val log = LoggerFactory.getLogger(FulfillmentOrderService::class.java)

    private companion object {
        /** 同码出库单不可复用（如前次补偿已取消）时，换 -R1/-R2… 后缀码重试的上限 */
        const val MAX_OB_CREATE_RETRY = 3
    }

    /**
     * #23：同一销售订单的「累计履约量校验 + 创建」互斥体（按 salesOrderCode 粒度，
     * 参照 InventoryService 的服务级锁模式）。并发两单对同一 SO 各履约 8/10 时，
     * 校验 listBySalesOrderCode 与落库若不在同一临界区，可双双通过校验造成超履约。
     * 不同 SO 之间无锁竞争；锁对象常驻（in-memory 开发态语义，可接受）。
     */
    private val createLocks = ConcurrentHashMap<String, Any>()

    private fun createLock(salesOrderCode: String): Any =
        createLocks.computeIfAbsent(salesOrderCode) { Any() }

    fun create(request: CreateFulfillmentOrderRequest): FulfillmentOrderResponse =
        synchronized(createLock(request.salesOrderCode)) {
            doCreate(request)
        }

    private fun doCreate(request: CreateFulfillmentOrderRequest): FulfillmentOrderResponse {
        if (fulfillmentOrderRepository.existsByCode(request.fulfillmentOrderCode)) {
            throw BusinessException(
                BusinessException.FULFILLMENT_CODE_DUPLICATE,
                "履约单编码已存在: ${request.fulfillmentOrderCode}"
            )
        }

        val so = salesOrderService.findByCode(request.salesOrderCode)
            ?: throw BusinessException(
                BusinessException.SALES_ORDER_NOT_FOUND,
                "销售订单不存在: ${request.salesOrderCode}"
            )

        if (so.status != SalesOrderStatus.CONFIRMED && so.status != SalesOrderStatus.FULFILLING) {
            throw BusinessException(
                BusinessException.SALES_ORDER_STATUS_INVALID,
                "仅CONFIRMED/FULFILLING状态可创建履约单，当前状态: ${so.status}"
            )
        }

        if (!warehouseExists(request.warehouseCode)) {
            throw BusinessException(
                BusinessException.WAREHOUSE_NOT_FOUND,
                "仓库不存在: ${request.warehouseCode}"
            )
        }

        // Enforce cumulative fulfillment qty ≤ order qty per product SKU.
        // 与下方落库在同一互斥区内（#23），并发创建不会双双通过累计量校验。
        request.items.forEach { reqItem ->
            val orderedQty = so.items.find { it.productSku == reqItem.skuCode }?.quantity
                ?: throw BusinessException(
                    BusinessException.FULFILLMENT_QTY_EXCEED,
                    "销售订单中不存在此产品SKU: ${reqItem.skuCode}"
                )
            val alreadyFulfilled = fulfillmentOrderRepository
                .listBySalesOrderCode(request.salesOrderCode)
                .filter { it.status != FulfillmentStatus.CANCELLED }
                .flatMap { it.items }
                .filter { it.skuCode == reqItem.skuCode }
                .sumOf { it.quantity }
            if (alreadyFulfilled + reqItem.quantity > orderedQty) {
                throw BusinessException(
                    BusinessException.FULFILLMENT_QTY_EXCEED,
                    "履约数量超过订单数量: SKU=${reqItem.skuCode}, 订单=$orderedQty, 已履约=$alreadyFulfilled, 本次=${reqItem.quantity}"
                )
            }
        }

        val fulfillment = FulfillmentOrder().apply {
            fulfillmentOrderCode = request.fulfillmentOrderCode
            salesOrderCode = request.salesOrderCode
            warehouseCode = request.warehouseCode
            status = FulfillmentStatus.PENDING
            items = request.items.map { FulfillmentItem(it.skuCode, it.quantity) }.toMutableList()
        }

        // Lock stock in inventory module by creating an OUTBOUND order (sourceType=SALES_ORDER).
        // OB_CODE_DUPLICATE 幂等处理：前次尝试已锁库存但履约单未落库时，视为锁已存在并续走创建流程。
        val outboundCode = createOutboundOrder(fulfillment)
        fulfillment.outboundOrderCode = outboundCode

        try {
            val saved = fulfillmentOrderRepository.saveIfAbsent(fulfillment)
            if (saved !== fulfillment) {
                // 并发同码（跨销售订单，未被 SO 级互斥区覆盖）抢先落库——判为编码冲突
                throw BusinessException(
                    BusinessException.FULFILLMENT_CODE_DUPLICATE,
                    "履约单编码已存在: ${request.fulfillmentOrderCode}"
                )
            }
        } catch (e: Exception) {
            // 本地落库失败：补偿取消远端出库单释放锁，避免孤儿锁（该履约单编码此后仍可重试创建）
            releaseOutboundOnSaveFailure(outboundCode)
            throw e
        }

        // Advance sales-order status
        if (so.status == SalesOrderStatus.CONFIRMED) {
            so.status = SalesOrderStatus.FULFILLING
        }

        return toResponse(fulfillment)
    }

    fun getByCode(code: String): FulfillmentOrderResponse {
        val f = findByCode(code)
            ?: throw BusinessException(BusinessException.FULFILLMENT_NOT_FOUND, "履约单不存在: $code")
        return toResponse(f)
    }

    fun list(
        pageable: Pageable,
        statuses: List<FulfillmentStatus>? = null,
    ): PageResponse<FulfillmentOrderResponse> {
        val page = if (statuses.isNullOrEmpty()) {
            fulfillmentOrderRepository.findAll(pageable)
        } else {
            fulfillmentOrderRepository.findByStatusIn(statuses, pageable)
        }
        return page.toResponse(::toResponse)
    }

    fun stats(): StatusStatsResponse {
        val byStatus = FulfillmentStatus.entries.associate {
            it.name to fulfillmentOrderRepository.countByStatus(it)
        }
        return StatusStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
        )
    }

    fun findBySalesOrderCode(salesOrderCode: String): List<FulfillmentOrder> {
        return fulfillmentOrderRepository.listBySalesOrderCode(salesOrderCode)
    }

    fun pick(code: String): FulfillmentOrderResponse {
        val f = findByCode(code)
            ?: throw BusinessException(BusinessException.FULFILLMENT_NOT_FOUND, "履约单不存在: $code")
        if (f.status != FulfillmentStatus.PENDING) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "仅PENDING状态可拣货，当前状态: ${f.status}"
            )
        }
        f.status = FulfillmentStatus.PICKING
        return toResponse(f)
    }

    fun cancel(code: String): FulfillmentOrderResponse {
        val f = findByCode(code)
            ?: throw BusinessException(BusinessException.FULFILLMENT_NOT_FOUND, "履约单不存在: $code")
        if (f.status != FulfillmentStatus.PENDING && f.status != FulfillmentStatus.PICKING) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "仅PENDING/PICKING状态可取消，当前状态: ${f.status}"
            )
        }

        // Release locked stock by cancelling the OUTBOUND order
        f.outboundOrderCode?.let { cancelOutboundOrder(it) }

        f.status = FulfillmentStatus.CANCELLED

        // Cascade-cancel packages not yet handed over (CREATED + PACKED)
        packageService.findByFulfillmentCode(code)
            .filter {
                it.status == cc.miaooo.waves.common.enum.PackageStatus.CREATED ||
                    it.status == cc.miaooo.waves.common.enum.PackageStatus.PACKED
            }
            .forEach { packageService.cancelInternal(it.packageCode) }

        // If SO has no live fulfillments, revert it to CONFIRMED
        salesOrderService.refreshStatus(f.salesOrderCode)

        return toResponse(f)
    }

    fun findByCode(code: String): FulfillmentOrder? =
        fulfillmentOrderRepository.findByCode(code)

    /** Called by PackageService when all packages of a fulfillment are HANDED_OVER. */
    fun markShippedIfAllHandedOver(code: String) {
        val f = findByCode(code) ?: return
        val pkgs = packageService.findByFulfillmentCode(code)
        if (pkgs.isNotEmpty() && pkgs.all { it.status == cc.miaooo.waves.common.enum.PackageStatus.HANDED_OVER }) {
            // Confirm the outbound order to deduct locked stock
            f.outboundOrderCode?.let { confirmOutboundOrder(it) }
            f.status = FulfillmentStatus.SHIPPED
            salesOrderService.refreshStatus(f.salesOrderCode)
        }
    }

    /** Called by PackageService when all packages of a fulfillment are PACKED. */
    fun markPackedIfAllPacked(code: String) {
        val f = findByCode(code) ?: return
        val pkgs = packageService.findByFulfillmentCode(code)
        if (pkgs.isNotEmpty() && pkgs.all { it.status == cc.miaooo.waves.common.enum.PackageStatus.PACKED }) {
            f.status = FulfillmentStatus.PACKED
        }
    }

    private fun warehouseExists(warehouseCode: String): Boolean {
        return try {
            val response = inventoryFeignClient.getWarehouseByCode(warehouseCode)
            response.code == 200
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.WAREHOUSE_NOT_FOUND,
                "调用 inventory 服务校验仓库失败: ${e.message}"
            )
        }
    }

    /**
     * 创建出库单锁库存，编码默认 OB-{履约单编码}。
     *
     * 撞 OB_CODE_DUPLICATE 时的幂等策略：
     * - 已有出库单处于 PROCESSING 且明细与本单一致 → 前次尝试「已锁库存、未落库」中断，
     *   锁仍在，直接复用该编码续走创建流程；
     * - 否则（如前次补偿已取消该出库单、锁已释放）→ 换 `-R1/-R2…` 后缀码重新锁定，
     *   避免该履约单编码永远建不出来。
     */
    private fun createOutboundOrder(f: FulfillmentOrder): String {
        val baseCode = "OB-${f.fulfillmentOrderCode}"
        var candidate = baseCode
        var retry = 0
        while (true) {
            try {
                createOutboundOrder(f, candidate)
                return candidate
            } catch (e: BusinessException) {
                if (e.code != BusinessException.OB_CODE_DUPLICATE) throw e
                if (holdsEquivalentLock(candidate, f)) return candidate
                if (++retry > MAX_OB_CREATE_RETRY) {
                    throw BusinessException(
                        BusinessException.OB_CODE_DUPLICATE,
                        "出库单编码冲突且已有单据不可复用，重试次数耗尽: $candidate"
                    )
                }
                log.warn("出库单编码 {} 已存在且不可复用，换后缀码重新锁定", candidate)
                candidate = "$baseCode-R$retry"
            }
        }
    }

    private fun createOutboundOrder(f: FulfillmentOrder, outboundOrderCode: String) {
        val request = CreateOutboundOrderRequest(
            outboundOrderCode = outboundOrderCode,
            warehouseCode = f.warehouseCode,
            sourceType = "SALES_ORDER",
            sourceCode = f.fulfillmentOrderCode,
            items = f.items.map { OutboundOrderItemDto(it.skuCode, it.quantity) }
        )
        try {
            // unwrapOrThrow 抛出携带上游业务 code 的 BusinessException（如 5004 库存不足），调用方可据此区分
            inventoryFeignClient.createOutboundOrder(request).unwrapOrThrow()
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "调用 inventory 服务创建出库单失败: ${e.message}"
            )
        }
    }

    /** 已有出库单是否仍持有与本履约单等价的锁（PROCESSING 且明细一致）。 */
    private fun holdsEquivalentLock(outboundOrderCode: String, f: FulfillmentOrder): Boolean {
        return try {
            val response = inventoryFeignClient.getOutboundOrderByCode(outboundOrderCode)
            val ob = response.data
            response.code == 200 && ob != null &&
                ob.status == OutboundOrderStatus.PROCESSING.name &&
                ob.items.sortedBy { it.skuCode } ==
                f.items.map { OutboundOrderItemDto(it.skuCode, it.quantity) }.sortedBy { it.skuCode }
        } catch (e: FeignException) {
            // 无法确认已有出库单状态——按不可复用处理，让后续步骤给出明确错误
            false
        }
    }

    /** save 失败的补偿路径：尽力取消远端出库单释放锁；补偿失败仅告警（需人工介入），不掩盖原始异常。 */
    private fun releaseOutboundOnSaveFailure(outboundOrderCode: String) {
        try {
            val response = inventoryFeignClient.cancelOutboundOrder(outboundOrderCode)
            if (response.code != 200) {
                log.warn(
                    "补偿取消出库单未成功（可能已被取消）: OB={}, code={}, msg={}",
                    outboundOrderCode, response.code, response.message
                )
            }
        } catch (e: Exception) {
            log.warn("补偿取消出库单失败，锁待人工释放: OB={}, {}", outboundOrderCode, e.message)
        }
    }

    private fun cancelOutboundOrder(outboundOrderCode: String) {
        try {
            inventoryFeignClient.cancelOutboundOrder(outboundOrderCode).unwrapOrThrow()
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "调用 inventory 服务取消出库单失败: ${e.message}"
            )
        }
    }

    private fun confirmOutboundOrder(outboundOrderCode: String) {
        try {
            inventoryFeignClient.confirmOutboundOrder(outboundOrderCode).unwrapOrThrow()
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "调用 inventory 服务确认出库单失败: ${e.message}"
            )
        }
    }

    fun toResponse(f: FulfillmentOrder): FulfillmentOrderResponse {
        return FulfillmentOrderResponse(
            id = f.id,
            fulfillmentOrderCode = f.fulfillmentOrderCode,
            salesOrderCode = f.salesOrderCode,
            warehouseCode = f.warehouseCode,
            outboundOrderCode = f.outboundOrderCode,
            status = f.status,
            items = f.items.map { FulfillmentItemResponse(it.skuCode, it.quantity) },
            packages = packageService.findByFulfillmentCode(f.fulfillmentOrderCode).map { packageService.toResponse(it) },
            createdAt = f.createdAt,
            updatedAt = f.updatedAt,
        )
    }
}
