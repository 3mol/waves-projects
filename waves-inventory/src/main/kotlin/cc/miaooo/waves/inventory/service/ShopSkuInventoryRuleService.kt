package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.common.enum.SellableStockSource
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.dto.ShopSkuInventoryRuleResponse
import cc.miaooo.waves.inventory.dto.UpsertShopSkuInventoryRuleRequest
import cc.miaooo.waves.inventory.entity.ShopInventoryRule
import cc.miaooo.waves.inventory.entity.ShopSkuInventoryRule
import cc.miaooo.waves.inventory.repository.ShopInventoryRuleRepository
import cc.miaooo.waves.inventory.repository.ShopSkuInventoryRuleRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal

data class EffectiveChannelRule(
    val shopCode: String,
    val skuCode: String,
    val effectiveMode: LogicalStockMode,
    val exclusiveQuota: Int,
    val exclusivePriority: Int,
    val effectiveShareRatio: BigDecimal,
    val effectiveSafetyStock: Int,
    val effectiveReportEnabled: Boolean,
    val effectiveSellableSource: SellableStockSource,
)

@Service
@Transactional
class ShopSkuInventoryRuleService @Autowired constructor(
    private val skuRuleRepository: ShopSkuInventoryRuleRepository,
    private val shopRuleRepository: ShopInventoryRuleRepository,
    private val baseReferenceValidator: BaseReferenceValidator = NoOpBaseReferenceValidator,
    private val recalcTrigger: ChannelRecalcTrigger? = null,
    private val activeShopProvider: ActiveShopProvider? = null,
) {

    @Transactional(readOnly = true)
    fun list(shopCode: String? = null, skuCode: String? = null): List<ShopSkuInventoryRuleResponse> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normSku = skuCode?.trim()?.takeIf { it.isNotEmpty() }
        val entities = when {
            normShop != null && normSku != null -> listOfNotNull(skuRuleRepository.findByShopCodeAndSkuCode(normShop, normSku))
            normShop != null -> skuRuleRepository.listByShopCode(normShop)
            normSku != null -> skuRuleRepository.listBySkuCode(normSku)
            else -> skuRuleRepository.findAllOrdered()
        }
        return entities.map(::toResponse)
    }

    fun upsert(
        shopCode: String,
        skuCode: String,
        request: UpsertShopSkuInventoryRuleRequest,
    ): ShopSkuInventoryRuleResponse {
        val normShop = shopCode.trim().uppercase()
        val normSku = skuCode.trim()
        if (normShop.isEmpty() || normSku.isEmpty()) {
            throw BusinessException(BusinessException.SHOP_SKU_RULE_INVALID, "店铺编码和 SKU 编码不能为空")
        }
        validateRequest(request)
        baseReferenceValidator.validateShopExists(normShop)

        val shopRule = shopRuleRepository.findByShopCode(normShop)
        val mergedMode = request.modeOverride ?: shopRule?.logicalStockMode ?: LogicalStockMode.DISABLED
        if (mergedMode == LogicalStockMode.SHARED_POOL) {
            val mergedRatio = request.shareRatioOverride ?: shopRule?.shareRatio ?: BigDecimal.ZERO
            if (mergedRatio <= BigDecimal.ZERO || mergedRatio > BigDecimal.ONE) {
                throw BusinessException(
                    BusinessException.SHOP_SKU_RULE_INVALID,
                    "生效模式为 SHARED_POOL 时，分配比例必须在 (0, 1] 范围内",
                )
            }
        }

        val entity = (skuRuleRepository.findByShopCodeAndSkuCode(normShop, normSku) ?: ShopSkuInventoryRule().apply {
            this.shopCode = normShop
            this.skuCode = normSku
        }).apply {
            modeOverride = request.modeOverride
            exclusiveQuota = request.exclusiveQuota
            exclusivePriority = request.exclusivePriority
            shareRatioOverride = request.shareRatioOverride
            safetyStockOverride = request.safetyStockOverride
            reportEnabledOverride = request.reportEnabledOverride
        }
        val saved = skuRuleRepository.save(entity)
        activeShopProvider?.invalidate()
        recalcTrigger?.enqueueSku(
            skuCode = normSku,
            reason = ChannelRecalcTriggerReason.SKU_RULE_CHANGED,
            referenceCode = "$normShop:$normSku",
        )
        return toResponse(saved)
    }

    fun delete(shopCode: String, skuCode: String) {
        val normShop = shopCode.trim().uppercase()
        val normSku = skuCode.trim()
        if (normShop.isEmpty() || normSku.isEmpty()) {
            throw BusinessException(BusinessException.SHOP_SKU_RULE_INVALID, "店铺编码和 SKU 编码不能为空")
        }
        val deleted = skuRuleRepository.deleteByShopCodeAndSkuCode(normShop, normSku)
        if (!deleted) {
            throw BusinessException(
                BusinessException.SHOP_SKU_RULE_NOT_FOUND,
                "未找到 SKU 级渠道库存覆写规则: shopCode=$normShop, skuCode=$normSku",
            )
        }
        recalcTrigger?.enqueueSku(
            skuCode = normSku,
            reason = ChannelRecalcTriggerReason.SKU_RULE_CHANGED,
            referenceCode = "$normShop:$normSku",
        )
    }

    fun resolveEffectiveRule(
        shopCode: String,
        skuCode: String,
        shopRule: ShopInventoryRule?,
        skuRule: ShopSkuInventoryRule?,
    ): EffectiveChannelRule {
        val effectiveMode = skuRule?.modeOverride ?: shopRule?.logicalStockMode ?: LogicalStockMode.DISABLED
        val exclusiveQuota = maxOf(0, skuRule?.exclusiveQuota ?: 0)
        val exclusivePriority = skuRule?.exclusivePriority ?: DEFAULT_EXCLUSIVE_PRIORITY
        val effectiveShareRatio = if (effectiveMode == LogicalStockMode.SHARED_POOL) {
            skuRule?.shareRatioOverride ?: shopRule?.shareRatio ?: BigDecimal.ZERO
        } else {
            BigDecimal.ZERO
        }
        val effectiveSafetyStock = maxOf(0, skuRule?.safetyStockOverride ?: shopRule?.safetyStock ?: 0)
        val effectiveReportEnabled = skuRule?.reportEnabledOverride ?: shopRule?.reportEnabled ?: false
        val effectiveSellableSource = if (
            shopRule?.sellableSource == SellableStockSource.LOGICAL &&
            effectiveMode != LogicalStockMode.DISABLED
        ) {
            SellableStockSource.LOGICAL
        } else {
            SellableStockSource.CENTRAL
        }
        return EffectiveChannelRule(
            shopCode = shopCode,
            skuCode = skuCode,
            effectiveMode = effectiveMode,
            exclusiveQuota = exclusiveQuota,
            exclusivePriority = exclusivePriority,
            effectiveShareRatio = effectiveShareRatio,
            effectiveSafetyStock = effectiveSafetyStock,
            effectiveReportEnabled = effectiveReportEnabled,
            effectiveSellableSource = effectiveSellableSource,
        )
    }

    private fun validateRequest(request: UpsertShopSkuInventoryRuleRequest) {
        if (request.exclusiveQuota != null && request.exclusiveQuota < 0) {
            throw BusinessException(BusinessException.SHOP_SKU_RULE_INVALID, "独占配额不能小于 0")
        }
        if (request.exclusivePriority < 0) {
            throw BusinessException(BusinessException.SHOP_SKU_RULE_INVALID, "独占优先级不能小于 0")
        }
        if (request.safetyStockOverride != null && request.safetyStockOverride < 0) {
            throw BusinessException(BusinessException.SHOP_SKU_RULE_INVALID, "安全库存覆写不能小于 0")
        }
        val ratio = request.shareRatioOverride
        if (ratio != null && (ratio <= BigDecimal.ZERO || ratio > BigDecimal.ONE)) {
            throw BusinessException(BusinessException.SHOP_SKU_RULE_INVALID, "共享池覆写比例必须在 (0, 1] 范围内")
        }
    }

    private fun toResponse(entity: ShopSkuInventoryRule): ShopSkuInventoryRuleResponse =
        ShopSkuInventoryRuleResponse(
            id = entity.id,
            shopCode = entity.shopCode,
            skuCode = entity.skuCode,
            modeOverride = entity.modeOverride,
            exclusiveQuota = entity.exclusiveQuota,
            exclusivePriority = entity.exclusivePriority,
            shareRatioOverride = entity.shareRatioOverride,
            safetyStockOverride = entity.safetyStockOverride,
            reportEnabledOverride = entity.reportEnabledOverride,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
        )

    companion object {
        private const val DEFAULT_EXCLUSIVE_PRIORITY = 100
    }
}
