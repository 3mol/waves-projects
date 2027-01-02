package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.inventory.dto.CrossPoolOverlapWarning
import cc.miaooo.waves.inventory.dto.LogicalInventoryFlowResponse
import cc.miaooo.waves.inventory.dto.LogicalInventoryResponse
import cc.miaooo.waves.inventory.dto.SellableInventoryQueryResponse
import cc.miaooo.waves.inventory.dto.SellableInventorySnapshotResponse
import cc.miaooo.waves.inventory.repository.LogicalInventoryFlowRepository
import cc.miaooo.waves.inventory.repository.LogicalInventoryRepository
import cc.miaooo.waves.inventory.repository.SellableInventorySnapshotRepository
import cc.miaooo.waves.inventory.repository.ShopInventoryRuleRepository
import cc.miaooo.waves.inventory.repository.WarehouseRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class ChannelInventoryQueryService(
    private val logicalInventoryRepository: LogicalInventoryRepository,
    private val logicalInventoryFlowRepository: LogicalInventoryFlowRepository,
    private val sellableInventorySnapshotRepository: SellableInventorySnapshotRepository,
    private val shopInventoryRuleRepository: ShopInventoryRuleRepository,
    private val warehouseRepository: WarehouseRepository,
    private val warehouseScopeResolver: WarehouseScopeResolver,
) {

    fun listLogicalInventory(
        shopCode: String?,
        skuCode: String?,
        scopeKey: String?,
        pageable: Pageable,
    ): PageResponse<LogicalInventoryResponse> =
        logicalInventoryRepository.search(shopCode, skuCode, scopeKey, pageable).toResponse { entity ->
            LogicalInventoryResponse(
                id = entity.id,
                shopCode = entity.shopCode,
                skuCode = entity.skuCode,
                scopeKey = entity.scopeKey,
                logicalMode = entity.logicalMode,
                centralQty = entity.centralQty,
                allocatedQty = entity.allocatedQty,
                ratioNormalized = entity.ratioNormalized,
                calcVersion = entity.calcVersion,
                updatedAt = entity.updatedAt,
                createdAt = entity.createdAt,
            )
        }

    fun listLogicalFlows(
        shopCode: String?,
        skuCode: String?,
        pageable: Pageable,
    ): PageResponse<LogicalInventoryFlowResponse> =
        logicalInventoryFlowRepository.search(shopCode, skuCode, pageable).toResponse { entity ->
            LogicalInventoryFlowResponse(
                id = entity.id,
                shopCode = entity.shopCode,
                skuCode = entity.skuCode,
                scopeKey = entity.scopeKey,
                logicalMode = entity.logicalMode,
                qtyBefore = entity.qtyBefore,
                qtyAfter = entity.qtyAfter,
                delta = entity.delta,
                centralQty = entity.centralQty,
                triggerReason = entity.triggerReason,
                referenceCode = entity.referenceCode,
                createdAt = entity.createdAt,
            )
        }

    fun querySellableSnapshots(
        shopCode: String?,
        skuCode: String?,
        platformSku: String?,
        pageable: Pageable,
    ): SellableInventoryQueryResponse {
        val snapshots = sellableInventorySnapshotRepository
            .search(shopCode, skuCode, platformSku, pageable)
            .toResponse { snap ->
                SellableInventorySnapshotResponse(
                    id = snap.id,
                    shopCode = snap.shopCode,
                    platformSku = snap.platformSku,
                    skuCode = snap.skuCode,
                    salesPlatform = snap.salesPlatform,
                    sellableSource = snap.sellableSource,
                    scopeKey = snap.scopeKey,
                    baseQty = snap.baseQty,
                    safetyStock = snap.safetyStock,
                    sellableQty = snap.sellableQty,
                    lastDispatchedQty = snap.lastDispatchedQty,
                    reportVersion = snap.reportVersion,
                    lastCalculatedAt = snap.lastCalculatedAt,
                    lastDispatchedAt = snap.lastDispatchedAt,
                    updatedAt = snap.updatedAt,
                    createdAt = snap.createdAt,
                )
            }
        return SellableInventoryQueryResponse(
            snapshots = snapshots,
            crossPoolWarnings = listCrossPoolOverlaps(),
        )
    }

    fun listCrossPoolOverlaps(): List<CrossPoolOverlapWarning> =
        warehouseScopeResolver.detectCrossPoolOverlaps(
            shopInventoryRuleRepository.findAllOrdered(),
            warehouseRepository.findAll(),
        )
}
