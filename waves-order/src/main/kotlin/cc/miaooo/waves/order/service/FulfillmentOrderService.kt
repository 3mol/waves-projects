package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.FulfillmentStatus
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
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class FulfillmentOrderService(
    private val fulfillmentOrderRepository: FulfillmentOrderRepository,
    private val salesOrderService: SalesOrderService,
    private val inventoryFeignClient: InventoryFeignClient,
    private val packageService: PackageService
) {

    fun create(request: CreateFulfillmentOrderRequest): FulfillmentOrderResponse {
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

        // Enforce cumulative fulfillment qty ≤ order qty per product SKU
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

        // Lock stock in inventory module by creating an OUTBOUND order (sourceType=SALES_ORDER)
        val outboundCode = createOutboundOrder(fulfillment)
        fulfillment.outboundOrderCode = outboundCode

        fulfillmentOrderRepository.save(fulfillment)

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

    fun list(pageable: Pageable): PageResponse<FulfillmentOrderResponse> =
        fulfillmentOrderRepository.findAll(pageable).toResponse(::toResponse)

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

    private fun createOutboundOrder(f: FulfillmentOrder): String {
        val request = CreateOutboundOrderRequest(
            outboundOrderCode = "OB-${f.fulfillmentOrderCode}",
            warehouseCode = f.warehouseCode,
            sourceType = "SALES_ORDER",
            sourceCode = f.fulfillmentOrderCode,
            items = f.items.map { OutboundOrderItemDto(it.skuCode, it.quantity) }
        )
        try {
            val response = inventoryFeignClient.createOutboundOrder(request)
            if (response.code != 200) {
                // Propagate upstream business code (e.g. 5004 insufficient stock) so callers can distinguish
                throw BusinessException(
                    response.code,
                    "创建出库单失败: ${response.message}"
                )
            }
            return request.outboundOrderCode
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "调用 inventory 服务创建出库单失败: ${e.message}"
            )
        }
    }

    private fun cancelOutboundOrder(outboundOrderCode: String) {
        try {
            val response = inventoryFeignClient.cancelOutboundOrder(outboundOrderCode)
            if (response.code != 200) {
                throw BusinessException(
                    response.code,
                    "取消出库单失败: ${response.message}"
                )
            }
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "调用 inventory 服务取消出库单失败: ${e.message}"
            )
        }
    }

    private fun confirmOutboundOrder(outboundOrderCode: String) {
        try {
            val response = inventoryFeignClient.confirmOutboundOrder(outboundOrderCode)
            if (response.code != 200) {
                throw BusinessException(
                    response.code,
                    "确认出库单失败: ${response.message}"
                )
            }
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
            packages = packageService.findByFulfillmentCode(f.fulfillmentOrderCode).map { packageService.toResponse(it) }
        )
    }
}
