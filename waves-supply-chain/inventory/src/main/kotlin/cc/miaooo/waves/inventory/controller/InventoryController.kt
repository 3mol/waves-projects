package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.InventoryQtyType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.dto.AdjustmentRequest
import cc.miaooo.waves.inventory.dto.InventoryResponse
import cc.miaooo.waves.inventory.dto.InventoryTransactionResponse
import cc.miaooo.waves.inventory.dto.QualityRequest
import cc.miaooo.waves.inventory.security.InventoryPermission
import cc.miaooo.waves.inventory.security.RequirePermission
import cc.miaooo.waves.inventory.service.InventoryService
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/inventory")
class InventoryController(private val inventoryService: InventoryService) {

    @RequirePermission(InventoryPermission.STOCK_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<InventoryResponse>> {
        val result = inventoryService.list(PageRequest.of(page, size))
        return ResponseDto.success(result.toResponse { it.toResponse() })
    }

    @RequirePermission(InventoryPermission.STOCK_READ)
    @GetMapping("/{warehouseCode}/{skuCode}")
    fun get(
        @PathVariable warehouseCode: String,
        @PathVariable skuCode: String
    ): ResponseDto<InventoryResponse> {
        // 全系统约定：查不到即抛 *_NOT_FOUND（HTTP 200 + code=5003），
        // 不再返回 success(null) 让调用方同时处理「code!=200」和「code=200 但 data=null」两种形态
        val inv = inventoryService.find(warehouseCode, skuCode)
            ?: throw BusinessException(
                BusinessException.INVENTORY_NOT_FOUND,
                "库存记录不存在: WH=$warehouseCode, SKU=$skuCode"
            )
        return ResponseDto.success(inv.toResponse())
    }

    @RequirePermission(InventoryPermission.STOCK_READ)
    @GetMapping("/by-warehouse/{warehouseCode}")
    fun listByWarehouse(@PathVariable warehouseCode: String): ResponseDto<List<InventoryResponse>> {
        return ResponseDto.success(
            inventoryService.listByWarehouse(warehouseCode).map { it.toResponse() }
        )
    }

    @RequirePermission(InventoryPermission.STOCK_READ)
    @GetMapping("/by-sku/{skuCode}")
    fun listBySku(@PathVariable skuCode: String): ResponseDto<List<InventoryResponse>> {
        return ResponseDto.success(inventoryService.listBySku(skuCode).map { it.toResponse() })
    }

    @RequirePermission(InventoryPermission.STOCK_ADJUST)
    @PostMapping("/quality-hold")
    fun qualityHold(@RequestBody request: QualityRequest): ResponseDto<Unit> {
        inventoryService.qualityHold(
            warehouseCode = request.warehouseCode,
            skuCode = request.skuCode,
            quantity = request.quantity,
            referenceCode = request.referenceCode,
            referenceType = request.referenceType
        )
        return ResponseDto.success()
    }

    @RequirePermission(InventoryPermission.STOCK_ADJUST)
    @PostMapping("/quality-release")
    fun qualityRelease(@RequestBody request: QualityRequest): ResponseDto<Unit> {
        inventoryService.qualityRelease(
            warehouseCode = request.warehouseCode,
            skuCode = request.skuCode,
            quantity = request.quantity,
            referenceCode = request.referenceCode,
            referenceType = request.referenceType
        )
        return ResponseDto.success()
    }

    @RequirePermission(InventoryPermission.STOCK_ADJUST)
    @PostMapping("/adjustment")
    fun adjustment(@RequestBody request: AdjustmentRequest): ResponseDto<Unit> {
        val qtyType = runCatching { InventoryQtyType.valueOf(request.qtyType) }.getOrElse {
            throw IllegalArgumentException("无效的 qtyType: ${request.qtyType}")
        }
        inventoryService.adjust(
            warehouseCode = request.warehouseCode,
            skuCode = request.skuCode,
            qtyType = qtyType,
            delta = request.quantity,
            referenceCode = request.referenceCode,
            referenceType = request.referenceType
        )
        return ResponseDto.success()
    }

    @RequirePermission(InventoryPermission.STOCK_READ)
    @GetMapping("/transaction")
    fun listTransactions(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) warehouseCode: String?,
        @RequestParam(required = false) skuCode: String?
    ): ResponseDto<PageResponse<InventoryTransactionResponse>> {
        val result = inventoryService.listTransactions(warehouseCode, skuCode, PageRequest.of(page, size))
        return ResponseDto.success(result.toResponse { it.toResponse() })
    }

    private fun cc.miaooo.waves.inventory.entity.Inventory.toResponse() = InventoryResponse(
        id = id,
        warehouseCode = warehouseCode,
        skuCode = skuCode,
        availableQty = availableQty,
        lockedQty = lockedQty,
        inTransitQty = inTransitQty,
        unavailableQty = unavailableQty,
        totalQty = availableQty + lockedQty + inTransitQty + unavailableQty,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun cc.miaooo.waves.inventory.entity.InventoryTransaction.toResponse() =
        InventoryTransactionResponse(
            id = id,
            warehouseCode = warehouseCode,
            skuCode = skuCode,
            txType = txType,
            qtyType = qtyType,
            quantity = quantity,
            balanceBefore = balanceBefore,
            balanceAfter = balanceAfter,
            referenceCode = referenceCode,
            referenceType = referenceType,
            createdAt = createdAt
        )
}
