package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.common.enum.SellableStockSource
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.dto.ShopInventoryRuleResponse
import cc.miaooo.waves.inventory.dto.UpsertShopInventoryRuleRequest
import cc.miaooo.waves.inventory.entity.ShopInventoryRule
import cc.miaooo.waves.inventory.repository.ShopInventoryRuleRepository
import cc.miaooo.waves.inventory.repository.WarehouseRepository
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal

@Service
@Transactional
class ShopInventoryRuleService @Autowired constructor(
    private val ruleRepository: ShopInventoryRuleRepository,
    private val warehouseRepository: WarehouseRepository,
    private val baseReferenceValidator: BaseReferenceValidator = NoOpBaseReferenceValidator,
    private val objectMapper: ObjectMapper = ObjectMapper(),
    private val recalcTrigger: ChannelRecalcTrigger? = null,
    private val activeShopProvider: ActiveShopProvider? = null,
) {

    @Transactional(readOnly = true)
    fun listAll(): List<ShopInventoryRuleResponse> =
        ruleRepository.findAllOrdered().map(::toResponse)

    @Transactional(readOnly = true)
    fun getByShopCode(shopCode: String): ShopInventoryRuleResponse {
        val normalized = normalizeCode(shopCode)
        val existing = ruleRepository.findByShopCode(normalized)
        return if (existing != null) {
            toResponse(existing)
        } else {
            ShopInventoryRuleResponse(
                id = null,
                shopCode = normalized,
                logicalStockMode = LogicalStockMode.DISABLED,
                shareRatio = BigDecimal.ZERO,
                sellableSource = SellableStockSource.CENTRAL,
                warehouseRegions = emptyList(),
                warehouseCodes = emptyList(),
                safetyStock = 0,
                reportEnabled = false,
                configured = false,
                createdAt = java.time.LocalDateTime.now(),
                updatedAt = java.time.LocalDateTime.now(),
            )
        }
    }

    fun upsert(shopCode: String, request: UpsertShopInventoryRuleRequest): ShopInventoryRuleResponse {
        val normalizedShop = normalizeCode(shopCode)
        if (normalizedShop.isEmpty()) {
            throw BusinessException(BusinessException.SHOP_RULE_INVALID, "店铺编码不能为空")
        }
        validateBusinessInvariants(request)

        val regions = request.warehouseRegions.map(::normalizeCode).filter { it.isNotEmpty() }.distinct()
        val warehouseCodes = request.warehouseCodes.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        baseReferenceValidator.validateShopExists(normalizedShop)
        if (regions.isNotEmpty()) {
            baseReferenceValidator.validateDictCodes(
                "WAREHOUSE_REGION",
                regions,
                BusinessException.SHOP_RULE_INVALID,
            )
        }
        val missingWarehouses = warehouseCodes.filterNot { warehouseRepository.existsByCode(it) }
        if (missingWarehouses.isNotEmpty()) {
            throw BusinessException(
                BusinessException.WAREHOUSE_NOT_FOUND,
                "指定的仓库编码不存在: ${missingWarehouses.joinToString(", ")}",
            )
        }

        val normalizedRatio = if (request.logicalStockMode == LogicalStockMode.SHARED_POOL) {
            request.shareRatio
        } else {
            BigDecimal.ZERO
        }

        val entity = (ruleRepository.findByShopCode(normalizedShop) ?: ShopInventoryRule().apply {
            this.shopCode = normalizedShop
        }).apply {
            logicalStockMode = request.logicalStockMode
            shareRatio = normalizedRatio
            sellableSource = request.sellableSource
            warehouseRegionsJson = objectMapper.writeValueAsString(regions)
            warehouseCodesJson = objectMapper.writeValueAsString(warehouseCodes)
            safetyStock = request.safetyStock
            reportEnabled = request.reportEnabled
        }
        val saved = ruleRepository.save(entity)
        activeShopProvider?.invalidate()
        recalcTrigger?.enqueueAllKnownSkus(ChannelRecalcTriggerReason.SHOP_RULE_CHANGED, normalizedShop)
        return toResponse(saved)
    }

    private fun validateBusinessInvariants(request: UpsertShopInventoryRuleRequest) {
        if (request.logicalStockMode == LogicalStockMode.DISABLED &&
            request.sellableSource == SellableStockSource.LOGICAL
        ) {
            throw BusinessException(
                BusinessException.SHOP_RULE_INVALID,
                "逻辑库存模式为 DISABLED 时，可售库存来源不能选择 LOGICAL",
            )
        }
        if (request.logicalStockMode == LogicalStockMode.SHARED_POOL) {
            if (request.shareRatio <= BigDecimal.ZERO || request.shareRatio > BigDecimal.ONE) {
                throw BusinessException(
                    BusinessException.SHOP_RULE_INVALID,
                    "共享池模式的分配比例必须在 (0, 1] 范围内",
                )
            }
        }
        if (request.safetyStock < 0) {
            throw BusinessException(
                BusinessException.SHOP_RULE_INVALID,
                "安全库存不能小于 0",
            )
        }
    }

    private fun normalizeCode(raw: String): String = raw.trim().uppercase()

    private fun parseList(json: String): List<String> =
        if (json.isBlank()) emptyList()
        else objectMapper.readValue(json, STRING_LIST_TYPE)

    private fun toResponse(entity: ShopInventoryRule): ShopInventoryRuleResponse =
        ShopInventoryRuleResponse(
            id = entity.id,
            shopCode = entity.shopCode,
            logicalStockMode = entity.logicalStockMode,
            shareRatio = entity.shareRatio,
            sellableSource = entity.sellableSource,
            warehouseRegions = parseList(entity.warehouseRegionsJson),
            warehouseCodes = parseList(entity.warehouseCodesJson),
            safetyStock = entity.safetyStock,
            reportEnabled = entity.reportEnabled,
            configured = true,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
        )

    companion object {
        private val STRING_LIST_TYPE = object : TypeReference<List<String>>() {}
    }
}
