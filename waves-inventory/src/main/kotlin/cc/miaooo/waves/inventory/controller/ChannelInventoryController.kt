package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.inventory.dto.CentralInventoryResponse
import cc.miaooo.waves.inventory.dto.ChannelReconcileRequest
import cc.miaooo.waves.inventory.dto.ChannelReconcileResponse
import cc.miaooo.waves.inventory.dto.CrossPoolOverlapWarning
import cc.miaooo.waves.inventory.dto.LogicalInventoryFlowResponse
import cc.miaooo.waves.inventory.dto.LogicalInventoryResponse
import cc.miaooo.waves.inventory.dto.SellableInventoryQueryResponse
import cc.miaooo.waves.inventory.security.InventoryPermission
import cc.miaooo.waves.inventory.security.RequirePermission
import cc.miaooo.waves.inventory.service.CentralInventoryService
import cc.miaooo.waves.inventory.service.ChannelInventoryQueryService
import cc.miaooo.waves.inventory.service.ChannelInventoryRecalcWorker
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/inventory/channel")
class ChannelInventoryController(
    private val centralInventoryService: CentralInventoryService,
    private val channelInventoryQueryService: ChannelInventoryQueryService,
    private val channelInventoryRecalcWorker: ChannelInventoryRecalcWorker,
) {

    @RequirePermission(InventoryPermission.CHANNEL_READ)
    @GetMapping("/central")
    fun listCentralInventory(
        @RequestParam(required = false) skuCode: String?,
        @RequestParam(required = false) warehouseRegions: List<String>?,
        @RequestParam(required = false) warehouseCodes: List<String>?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<CentralInventoryResponse>> =
        ResponseDto.success(
            centralInventoryService.queryCentralInventory(
                skuCode = skuCode,
                warehouseRegions = warehouseRegions.orEmpty(),
                warehouseCodes = warehouseCodes.orEmpty(),
                pageable = PageRequest.of(page, size),
            ),
        )

    @RequirePermission(InventoryPermission.CHANNEL_READ)
    @GetMapping("/logical")
    fun listLogicalInventory(
        @RequestParam(required = false) shopCode: String?,
        @RequestParam(required = false) skuCode: String?,
        @RequestParam(required = false) scopeKey: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<LogicalInventoryResponse>> =
        ResponseDto.success(
            channelInventoryQueryService.listLogicalInventory(
                shopCode = shopCode,
                skuCode = skuCode,
                scopeKey = scopeKey,
                pageable = PageRequest.of(page, size),
            ),
        )

    @RequirePermission(InventoryPermission.CHANNEL_READ)
    @GetMapping("/logical/flows")
    fun listLogicalFlows(
        @RequestParam(required = false) shopCode: String?,
        @RequestParam(required = false) skuCode: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<LogicalInventoryFlowResponse>> =
        ResponseDto.success(
            channelInventoryQueryService.listLogicalFlows(
                shopCode = shopCode,
                skuCode = skuCode,
                pageable = PageRequest.of(page, size),
            ),
        )

    @RequirePermission(InventoryPermission.CHANNEL_READ)
    @GetMapping("/overlaps")
    fun listCrossPoolOverlaps(): ResponseDto<List<CrossPoolOverlapWarning>> =
        ResponseDto.success(channelInventoryQueryService.listCrossPoolOverlaps())

    @RequirePermission(InventoryPermission.CHANNEL_READ)
    @GetMapping("/sellable")
    fun listSellableSnapshots(
        @RequestParam(required = false) shopCode: String?,
        @RequestParam(required = false) skuCode: String?,
        @RequestParam(required = false) platformSku: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<SellableInventoryQueryResponse> =
        ResponseDto.success(
            channelInventoryQueryService.querySellableSnapshots(
                shopCode = shopCode,
                skuCode = skuCode,
                platformSku = platformSku,
                pageable = PageRequest.of(page, size),
            ),
        )

    @RequirePermission(InventoryPermission.CHANNEL_RECONCILE)
    @PostMapping("/reconcile")
    fun reconcile(
        @RequestBody(required = false) request: ChannelReconcileRequest?,
    ): ResponseDto<ChannelReconcileResponse> =
        ResponseDto.success(channelInventoryRecalcWorker.reconcile(request ?: ChannelReconcileRequest()))
}
