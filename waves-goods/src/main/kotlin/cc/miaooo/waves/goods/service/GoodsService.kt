package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.GoodsListingChangeType
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.GoodsListingChanged
import cc.miaooo.waves.common.event.GoodsListingChangedPayload
import cc.miaooo.waves.common.event.PlatformProductSyncedPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.AttributeRequest
import cc.miaooo.waves.goods.dto.AttributeTripleResponse
import cc.miaooo.waves.goods.dto.BindShopRequest
import cc.miaooo.waves.goods.dto.CreateGoodsRequest
import cc.miaooo.waves.goods.dto.GoodsResponse
import cc.miaooo.waves.goods.entity.AttributeGroupItem
import cc.miaooo.waves.goods.entity.AttributeTriple
import cc.miaooo.waves.goods.entity.Goods
import cc.miaooo.waves.goods.repository.GoodsRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

object NoOpGoodsEventPublisher : EventPublisher {
    override fun publish(event: DomainEvent<*, *>) = Unit
}

@Service
@Transactional
class GoodsService @Autowired constructor(
    private val goodsRepository: GoodsRepository,
    private val attributeDefService: AttributeDefService,
    private val attributeGroupService: AttributeGroupService,
    private val skuService: SkuService,
    private val baseShopValidator: GoodsBaseShopValidator = NoOpGoodsBaseShopValidator,
    private val eventPublisher: EventPublisher = NoOpGoodsEventPublisher,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun createGoods(request: CreateGoodsRequest): GoodsResponse {
        val normalizedShopCode = request.shopCode.trim().uppercase()
        val normalizedPlatformSku = request.platformSku.trim()
        val shop = baseShopValidator.resolveShop(normalizedShopCode)

        val resolvedPlatform = if (shop != null) {
            if (request.salesPlatform.isNotBlank() &&
                !request.salesPlatform.trim().equals(shop.salesPlatform.name, ignoreCase = true)
            ) {
                throw BusinessException(
                    BusinessException.GOODS_SHOP_PLATFORM_MISMATCH,
                    "店铺 $normalizedShopCode 所属平台为 ${shop.salesPlatform.name}，与请求平台 ${request.salesPlatform} 不一致",
                )
            }
            shop.salesPlatform.name
        } else {
            if (request.salesPlatform.isBlank()) {
                throw BusinessException(
                    BusinessException.GOODS_SHOP_PLATFORM_MISMATCH,
                    "未启用基础店铺校验时必须显式指定销售平台",
                )
            }
            request.salesPlatform.trim().uppercase()
        }

        if (goodsRepository.existsByShopCodeAndPlatformSku(normalizedShopCode, normalizedPlatformSku)) {
            throw BusinessException(
                BusinessException.PLATFORM_SKU_DUPLICATE,
                "店铺 $normalizedShopCode 下平台SKU已存在: $normalizedPlatformSku",
            )
        }
        val normalizedRelatedSku = request.relatedSkuCode?.trim()?.takeIf { it.isNotEmpty() }
        if (normalizedRelatedSku != null) {
            skuService.findBySkuCode(normalizedRelatedSku)
                ?: throw BusinessException(BusinessException.SKU_NOT_FOUND, "关联SKU不存在: $normalizedRelatedSku")
        }
        if (request.salesStatus == SalesStatus.ON_SALE && normalizedRelatedSku == null) {
            throw BusinessException(
                BusinessException.GOODS_ON_SALE_REQUIRES_SKU,
                "上架前必须关联产品 SKU: $normalizedPlatformSku",
            )
        }

        val productItems = attributeGroupService.resolveAttributeCodes(
            request.productAttributeGroupCodes,
            request.extraProductAttributeCodes,
        )
        val productAttrs = resolveAndFillAttributes(productItems, request.productAttributes)

        val platformItems = attributeGroupService.resolveAttributeCodes(
            request.platformAttributeGroupCodes,
            request.extraPlatformAttributeCodes,
        )
        val platformAttrs = resolveAndFillAttributes(platformItems, request.platformAttributes)

        val goods = Goods().apply {
            shopCode = normalizedShopCode
            platformSku = normalizedPlatformSku
            relatedSkuCode = normalizedRelatedSku
            salesId = request.salesId
            name = request.name
            salesStatus = request.salesStatus
            salesPlatform = resolvedPlatform
            productAttributeGroupCodes = request.productAttributeGroupCodes.toMutableList()
            extraProductAttributeCodes = request.extraProductAttributeCodes.toMutableList()
            this.productAttributes = productAttrs
            platformAttributeGroupCodes = request.platformAttributeGroupCodes.toMutableList()
            extraPlatformAttributeCodes = request.extraPlatformAttributeCodes.toMutableList()
            this.platformAttributes = platformAttrs
        }
        val saved = goodsRepository.save(goods)

        if (saved.salesStatus == SalesStatus.ON_SALE || !saved.relatedSkuCode.isNullOrBlank()) {
            publishListingChanged(saved, previousRelatedSkuCode = null, changeType = GoodsListingChangeType.CREATED)
        }

        return toResponse(saved)
    }

    fun getGoodsById(id: Long): GoodsResponse {
        val goods = goodsRepository.findById(id)
            ?: throw BusinessException(BusinessException.GOODS_NOT_FOUND, "商品不存在: $id")
        return toResponse(goods)
    }

    fun listGoods(
        pageable: Pageable,
        shopCode: String? = null,
        salesPlatform: String? = null,
        salesStatus: SalesStatus? = null,
    ): PageResponse<GoodsResponse> {
        val normalizedShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normalizedPlatform = salesPlatform?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        return goodsRepository.search(normalizedShop, normalizedPlatform, salesStatus, pageable).toResponse(::toResponse)
    }

    fun listGoodsBySkuCode(skuCode: String): List<GoodsResponse> {
        return goodsRepository.listByRelatedSkuCode(skuCode).map { toResponse(it) }
    }

    fun listOnSale(): List<GoodsResponse> {
        return goodsRepository.listBySalesStatus(SalesStatus.ON_SALE).map { toResponse(it) }
    }

    fun listGoodsByShop(shopCode: String, salesStatus: SalesStatus? = null): List<GoodsResponse> {
        val normalizedShop = shopCode.trim().uppercase()
        return goodsRepository.listByShopCode(normalizedShop, salesStatus).map { toResponse(it) }
    }

    fun findByShopAndPlatformSku(shopCode: String, platformSku: String): GoodsResponse {
        val normalizedShop = shopCode.trim().uppercase()
        val normalizedSku = platformSku.trim()
        val goods = goodsRepository.findByShopCodeAndPlatformSku(normalizedShop, normalizedSku)
            ?: throw BusinessException(
                BusinessException.GOODS_NOT_FOUND,
                "店铺 $normalizedShop 下商品不存在: $normalizedSku",
            )
        return toResponse(goods)
    }

    fun findByPlatformSku(platformSku: String): GoodsResponse {
        val matches = goodsRepository.listByPlatformSku(platformSku.trim())
        if (matches.isEmpty()) {
            throw BusinessException(BusinessException.GOODS_NOT_FOUND, "商品不存在: $platformSku")
        }
        if (matches.size > 1) {
            throw BusinessException(
                BusinessException.GOODS_PLATFORM_SKU_AMBIGUOUS,
                "平台SKU $platformSku 在多个店铺存在刊登（${matches.joinToString(",") { it.shopCode }}），请改用按店铺与平台SKU精确查询",
            )
        }
        return toResponse(matches.single())
    }

    fun updateStatus(id: Long, salesStatus: SalesStatus): GoodsResponse {
        val goods = goodsRepository.findById(id)
            ?: throw BusinessException(BusinessException.GOODS_NOT_FOUND, "商品不存在: $id")
        if (salesStatus == SalesStatus.ON_SALE && goods.relatedSkuCode.isNullOrBlank()) {
            throw BusinessException(
                BusinessException.GOODS_ON_SALE_REQUIRES_SKU,
                "上架前必须关联产品 SKU: ${goods.platformSku}",
            )
        }
        val previousStatus = goods.salesStatus
        goods.salesStatus = salesStatus
        val saved = goodsRepository.save(goods)
        if (previousStatus != salesStatus && (previousStatus == SalesStatus.ON_SALE || salesStatus == SalesStatus.ON_SALE)) {
            publishListingChanged(saved, previousRelatedSkuCode = null, changeType = GoodsListingChangeType.STATUS_CHANGED)
        }
        return toResponse(saved)
    }

    fun linkSku(id: Long, skuCode: String): GoodsResponse {
        val goods = goodsRepository.findById(id)
            ?: throw BusinessException(BusinessException.GOODS_NOT_FOUND, "商品不存在: $id")
        val normalizedSku = skuCode.trim()
        skuService.findBySkuCode(normalizedSku)
            ?: throw BusinessException(BusinessException.SKU_NOT_FOUND, "关联SKU不存在: $normalizedSku")
        val previousSkuCode = goods.relatedSkuCode
        goods.relatedSkuCode = normalizedSku
        val saved = goodsRepository.save(goods)
        if (previousSkuCode != normalizedSku) {
            publishListingChanged(
                goods = saved,
                previousRelatedSkuCode = previousSkuCode,
                changeType = GoodsListingChangeType.SKU_LINKED,
                aggregateOverride = normalizedSku,
            )
            if (!previousSkuCode.isNullOrBlank()) {
                publishListingChanged(
                    goods = saved,
                    previousRelatedSkuCode = previousSkuCode,
                    changeType = GoodsListingChangeType.SKU_LINKED,
                    aggregateOverride = previousSkuCode,
                )
            }
        }
        return toResponse(saved)
    }

    fun bindShop(id: Long, request: BindShopRequest): GoodsResponse {
        val goods = goodsRepository.findById(id)
            ?: throw BusinessException(BusinessException.GOODS_NOT_FOUND, "商品不存在: $id")
        val targetShopCode = request.shopCode.trim().uppercase()
        val shop = baseShopValidator.resolveShop(targetShopCode)
        if (shop != null && !goods.salesPlatform.equals(shop.salesPlatform.name, ignoreCase = true)) {
            throw BusinessException(
                BusinessException.GOODS_SHOP_PLATFORM_MISMATCH,
                "目标店铺 $targetShopCode 平台为 ${shop.salesPlatform.name}，与商品平台 ${goods.salesPlatform} 不一致",
            )
        }
        if (targetShopCode == goods.shopCode) {
            return toResponse(goods)
        }
        if (goodsRepository.existsByShopCodeAndPlatformSku(targetShopCode, goods.platformSku)) {
            throw BusinessException(
                BusinessException.PLATFORM_SKU_DUPLICATE,
                "目标店铺 $targetShopCode 已存在平台SKU: ${goods.platformSku}",
            )
        }
        goods.shopCode = targetShopCode
        val saved = goodsRepository.save(goods)
        publishListingChanged(saved, previousRelatedSkuCode = null, changeType = GoodsListingChangeType.SHOP_BOUND)
        return toResponse(saved)
    }

    /**
     * 消费 `PlatformProductSynced` 幂等 Upsert 平台商品刊登：
     * - 更新已有刊登时仅同步名称、外部 ID 与外部下架联动，**绝不覆写运营已绑定的 `relatedSkuCode`**；
     * - 新增刊登时仅在 `autoBindSku=true` 且内部存在同码 SKU 时自动绑定并按外部状态上架，
     *   否则以 `DRAFT` 落库，严守 `GOODS_ON_SALE_REQUIRES_SKU`。
     */
    fun upsertFromPlatformProduct(
        payload: PlatformProductSyncedPayload,
        autoBindSku: Boolean = false,
    ): GoodsResponse {
        val shopCode = payload.shopCode.trim().uppercase()
        val platformSku = payload.platformSku.trim()
        val salesPlatform = payload.salesPlatform.name
        val displayName = listOfNotNull(
            payload.title.trim().takeIf { it.isNotEmpty() },
            payload.variantTitle?.trim()?.takeIf { it.isNotEmpty() },
        ).joinToString(" - ").ifEmpty { platformSku }
        val extStatus = payload.externalStatus.trim().lowercase()
        val externalActive = extStatus in setOf("published", "on_sale", "active")

        val existing = goodsRepository.findByShopCodeAndPlatformSku(shopCode, platformSku)
        if (existing != null) {
            existing.name = displayName
            existing.salesId = payload.externalProductId.trim().ifEmpty { existing.salesId }
            val previousStatus = existing.salesStatus
            if (!externalActive && previousStatus == SalesStatus.ON_SALE) {
                existing.salesStatus = SalesStatus.OFF_SALE
            }
            val saved = goodsRepository.save(existing)
            if (previousStatus != saved.salesStatus) {
                publishListingChanged(saved, previousRelatedSkuCode = null, changeType = GoodsListingChangeType.STATUS_CHANGED)
            }
            return toResponse(saved)
        }

        val matchedSku = if (autoBindSku) skuService.findBySkuCode(platformSku)?.skuCode else null
        val targetStatus = if (matchedSku != null && externalActive) SalesStatus.ON_SALE else SalesStatus.DRAFT
        val goods = Goods().apply {
            this.shopCode = shopCode
            this.platformSku = platformSku
            this.relatedSkuCode = matchedSku
            this.salesId = payload.externalProductId.trim().ifEmpty { platformSku }
            this.name = displayName
            this.salesStatus = targetStatus
            this.salesPlatform = salesPlatform
        }
        val saved = goodsRepository.save(goods)
        if (saved.salesStatus == SalesStatus.ON_SALE || !saved.relatedSkuCode.isNullOrBlank()) {
            publishListingChanged(saved, previousRelatedSkuCode = null, changeType = GoodsListingChangeType.CREATED)
        }
        return toResponse(saved)
    }

    /**
     * SPU 刊登成功回调后幂等 Upsert SKU 级 `goods`（仅写入既有字段，`goods` 表结构零改动），并触发 `GoodsListingChanged`。
     */
    fun upsertFromSpuPublish(
        shopCode: String,
        salesPlatform: String,
        platformSku: String,
        relatedSkuCode: String,
        externalProductId: String,
        displayName: String,
        active: Boolean,
    ): GoodsResponse {
        val normShop = shopCode.trim().uppercase()
        val normPlatformSku = platformSku.trim()
        val normRelatedSku = relatedSkuCode.trim()
        val normPlatform = salesPlatform.trim().uppercase()
        val targetStatus = if (active) SalesStatus.ON_SALE else SalesStatus.DRAFT

        val existing = goodsRepository.findByShopCodeAndPlatformSku(normShop, normPlatformSku)
        if (existing != null) {
            val previousRelated = existing.relatedSkuCode
            existing.relatedSkuCode = normRelatedSku
            existing.salesId = externalProductId.trim().ifEmpty { existing.salesId }
            existing.name = displayName.trim().ifEmpty { existing.name }
            existing.salesPlatform = normPlatform
            existing.salesStatus = targetStatus
            val saved = goodsRepository.save(existing)
            publishListingChanged(saved, previousRelatedSkuCode = previousRelated, changeType = GoodsListingChangeType.STATUS_CHANGED)
            return toResponse(saved)
        }

        val goods = Goods().apply {
            this.shopCode = normShop
            this.platformSku = normPlatformSku
            this.relatedSkuCode = normRelatedSku
            this.salesId = externalProductId.trim().ifEmpty { normPlatformSku }
            this.name = displayName.trim().ifEmpty { normPlatformSku }
            this.salesStatus = targetStatus
            this.salesPlatform = normPlatform
        }
        val saved = goodsRepository.save(goods)
        publishListingChanged(saved, previousRelatedSkuCode = null, changeType = GoodsListingChangeType.CREATED)
        return toResponse(saved)
    }

    /**
     * SPU 下架成功回调后将对应在售 `goods` 置为 `OFF_SALE` 并触发 `GoodsListingChanged`。
     */
    fun markOffSaleFromSpuUnpublish(shopCode: String, platformSkus: Collection<String>) {
        val normShop = shopCode.trim().uppercase()
        for (rawSku in platformSkus) {
            val sku = rawSku.trim()
            if (sku.isEmpty()) continue
            val existing = goodsRepository.findByShopCodeAndPlatformSku(normShop, sku) ?: continue
            if (existing.salesStatus == SalesStatus.ON_SALE) {
                existing.salesStatus = SalesStatus.OFF_SALE
                val saved = goodsRepository.save(existing)
                publishListingChanged(saved, previousRelatedSkuCode = null, changeType = GoodsListingChangeType.STATUS_CHANGED)
            }
        }
    }

    private fun publishListingChanged(
        goods: Goods,
        previousRelatedSkuCode: String?,
        changeType: GoodsListingChangeType,
        aggregateOverride: String? = null,
    ) {
        val aggregateId = aggregateOverride
            ?: goods.relatedSkuCode
            ?: previousRelatedSkuCode
            ?: goods.platformSku
        val event = GoodsListingChanged(
            aggregateId = aggregateId,
            payload = GoodsListingChangedPayload(
                goodsId = goods.id,
                shopCode = goods.shopCode,
                platformSku = goods.platformSku,
                salesPlatform = goods.salesPlatform,
                salesStatus = goods.salesStatus,
                relatedSkuCode = goods.relatedSkuCode,
                previousRelatedSkuCode = previousRelatedSkuCode,
                changeType = changeType,
            ),
        )
        if (eventPublisher.isTransactional) {
            eventPublisher.publish(event)
            return
        }
        val publish: () -> Unit = {
            runCatching { eventPublisher.publish(event) }
                .onFailure { log.warn("发布商品刊登变更事件失败 aggregate={}: {}", aggregateId, it.message) }
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    override fun afterCommit() {
                        publish()
                    }
                },
            )
        } else {
            publish()
        }
    }

    private fun resolveAndFillAttributes(
        resolvedItems: List<AttributeGroupItem>,
        fillValues: List<AttributeRequest>,
    ): MutableList<AttributeTriple> {
        val fillMap = fillValues.associateBy { it.code }

        return resolvedItems.map { item ->
            val attrDef = attributeDefService.findByCode(item.attributeCode)
                ?: throw BusinessException(BusinessException.ATTR_DEF_NOT_FOUND, "属性定义不存在: ${item.attributeCode}")

            val filledValue = fillMap[item.attributeCode]?.value ?: ""

            if (item.required && filledValue.isBlank()) {
                throw BusinessException(BusinessException.ATTR_REQUIRED_MISSING, "必填属性缺失: ${attrDef.name}")
            }

            if (attrDef.valueType == cc.miaooo.waves.common.enum.AttributeValueType.ENUM &&
                filledValue.isNotBlank() &&
                attrDef.options.isNotEmpty() &&
                filledValue !in attrDef.options
            ) {
                throw BusinessException(
                    BusinessException.ATTR_ENUM_VALUE_INVALID,
                    "枚举属性值无效: ${attrDef.name}, 可选值: ${attrDef.options}",
                )
            }

            AttributeTriple(
                code = item.attributeCode,
                name = attrDef.name,
                value = filledValue,
                unit = attrDef.unit,
                valueType = attrDef.valueType,
            )
        }.toMutableList()
    }

    private fun toResponse(goods: Goods): GoodsResponse {
        val relatedSku = goods.relatedSkuCode?.let { skuService.findBySkuCode(it) }

        val productAttrs = goods.productAttributes.map {
            AttributeTripleResponse(it.code, it.name, it.value, it.unit, it.valueType)
        }
        val platformAttrs = goods.platformAttributes.map {
            AttributeTripleResponse(it.code, it.name, it.value, it.unit, it.valueType)
        }

        return GoodsResponse(
            id = goods.id,
            shopCode = goods.shopCode,
            platformSku = goods.platformSku,
            relatedSkuCode = goods.relatedSkuCode,
            relatedSkuName = relatedSku?.name,
            salesId = goods.salesId,
            name = goods.name,
            salesStatus = goods.salesStatus,
            salesPlatform = goods.salesPlatform,
            productAttributes = productAttrs,
            platformAttributes = platformAttrs,
            createdAt = goods.createdAt,
            updatedAt = goods.updatedAt,
        )
    }
}
