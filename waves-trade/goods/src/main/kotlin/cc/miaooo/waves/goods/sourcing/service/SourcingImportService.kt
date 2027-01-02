package cc.miaooo.waves.goods.sourcing.service

import cc.miaooo.waves.common.enum.AttributeValueType
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.SourcingDraftImported
import cc.miaooo.waves.common.event.SourcingDraftImportedPayload
import cc.miaooo.waves.common.event.SourcingImportedSkuPayload
import cc.miaooo.waves.common.event.SourcingPriceTierPayload
import cc.miaooo.waves.common.event.SourcingSupplierPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.AttributeRequest
import cc.miaooo.waves.goods.dto.CreateAttributeDefRequest
import cc.miaooo.waves.goods.dto.CreateSingleSkuRequest
import cc.miaooo.waves.goods.dto.CreateSpuRequest
import cc.miaooo.waves.goods.repository.SkuRepository
import cc.miaooo.waves.goods.repository.SpuRepository
import cc.miaooo.waves.goods.service.AttributeDefService
import cc.miaooo.waves.goods.service.CategoryService
import cc.miaooo.waves.goods.service.GoodsService
import cc.miaooo.waves.goods.service.NoOpGoodsEventPublisher
import cc.miaooo.waves.goods.service.SkuService
import cc.miaooo.waves.goods.service.SpuService
import cc.miaooo.waves.goods.sourcing.dto.SourcingImportResponse
import cc.miaooo.waves.goods.sourcing.dto.SourcingSkuDraftDto
import cc.miaooo.waves.goods.sourcing.dto.SpecMappingDto
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraftStatus
import cc.miaooo.waves.goods.sourcing.entity.SpecMappingMode
import cc.miaooo.waves.goods.sourcing.media.LocalMockMediaUploader
import cc.miaooo.waves.goods.sourcing.repository.SourcingDraftRepository
import cc.miaooo.waves.goods.util.AssetUrlResolver
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.math.BigDecimal
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime

/**
 * 人工显式确认入库服务：
 * - 执行 8 项阻断校验；
 * - 单事务内按需创建 `AttributeDef` → `Spu`（素材中心/RustFS 图片）→ 勾选的 `Sku`（带规格属性）；
 * - 完成后锁定草稿为 `IMPORTED`，绝不自动创建 `Goods` 或自动刊登。
 */
@Service
@Transactional
class SourcingImportService @Autowired constructor(
    private val draftRepository: SourcingDraftRepository,
    private val draftService: SourcingDraftService,
    private val categoryService: CategoryService,
    private val attributeDefService: AttributeDefService,
    private val spuRepository: SpuRepository,
    private val skuRepository: SkuRepository,
    private val spuService: SpuService,
    private val skuService: SkuService,
    private val eventPublisher: EventPublisher = NoOpGoodsEventPublisher,
) {

    private val log = LoggerFactory.getLogger(javaClass)
    private val objectMapper: ObjectMapper = jacksonObjectMapper()

    fun importDraft(draftCode: String, requestOrigin: String? = null): SourcingImportResponse {
        val draft = draftService.requireDraft(draftCode)

        // 校验 1：草稿状态必须为 DRAFT
        if (draft.draftStatus != SourcingDraftStatus.DRAFT) {
            throw BusinessException(
                BusinessException.SOURCING_DRAFT_STATUS_INVALID,
                "仅待清洗草稿（DRAFT）允许入库，当前状态: ${draft.draftStatus}",
            )
        }

        val categoryCode = draft.targetCategoryCode.trim()
        val spuCode = draft.targetSpuCode.trim()
        val title = draft.title.trim()
        val brand = draft.brand.trim()
        val imageUrls = draftService.readStringList(draft.imagesJson).map { it.trim() }.filter { it.isNotEmpty() }
        val specMappings = draftService.readSpecMappings(draft.specMappingsJson)
        val allSkus = draftService.readSkuDrafts(draft.skuDraftsJson)
        val selectedSkus = allSkus.filter { it.selected }

        // 校验 2：类目非空且存在
        if (categoryCode.isEmpty() || !categoryService.existsByCode(categoryCode)) {
            throw BusinessException(BusinessException.CATEGORY_NOT_FOUND, "目标类目为空或不存在: $categoryCode")
        }
        // 校验 3：SPU 编码非空且不重
        if (spuCode.isEmpty()) {
            throw BusinessException(BusinessException.SOURCING_DRAFT_STATUS_INVALID, "目标 SPU 编码不能为空")
        }
        if (spuRepository.existsBySpuCode(spuCode)) {
            throw BusinessException(BusinessException.SPU_CODE_DUPLICATE, "SPU编码已存在: $spuCode")
        }
        // 校验 4：标题与品牌均非空
        if (title.isEmpty() || brand.isEmpty()) {
            throw BusinessException(BusinessException.SOURCING_DRAFT_STATUS_INVALID, "商品标题与品牌均为必填项")
        }
        // 校验 5：至少勾选 1 条 SKU
        if (selectedSkus.isEmpty()) {
            throw BusinessException(BusinessException.SOURCING_DRAFT_STATUS_INVALID, "请至少勾选 1 条 SKU 后再确认入库")
        }
        // 校验 6 & 7：勾选 SKU 编码无重无冲突、名称非空、价格 >= 0
        val seenSkuCodes = mutableSetOf<String>()
        for (sku in selectedSkus) {
            val code = sku.skuCode.trim()
            if (code.isEmpty()) {
                throw BusinessException(BusinessException.SOURCING_DRAFT_STATUS_INVALID, "勾选的 SKU 编码不能为空")
            }
            if (!seenSkuCodes.add(code)) {
                throw BusinessException(BusinessException.SKU_CODE_DUPLICATE, "草稿内存在重复 SKU 编码: $code")
            }
            if (skuRepository.existsBySkuCode(code)) {
                throw BusinessException(BusinessException.SKU_CODE_DUPLICATE, "SKU编码已存在: $code")
            }
            if (sku.name.trim().isEmpty()) {
                throw BusinessException(BusinessException.SOURCING_DRAFT_STATUS_INVALID, "SKU 名称不能为空: $code")
            }
            if (sku.salePrice < BigDecimal.ZERO) {
                throw BusinessException(BusinessException.SOURCING_DRAFT_STATUS_INVALID, "SKU 售价不能为负数: $code")
            }
        }

        // 校验 8：验证已有属性映射并检查 ENUM 可选值
        val resolvedAxisToAttrCode = LinkedHashMap<String, String>()
        val createdAttrCodes = mutableListOf<String>()
        val attrCodesForSpu = LinkedHashSet<String>()
        val effectiveMappings = ensureDefaultMappings(specMappings, selectedSkus)

        for (mapping in effectiveMappings) {
            val axis = mapping.sourceAxisName.trim()
            if (axis.isEmpty()) continue
            when (mapping.mode) {
                SpecMappingMode.MAP_EXISTING -> {
                    val targetCode = mapping.targetAttributeCode?.trim().orEmpty()
                    if (targetCode.isEmpty()) {
                        throw BusinessException(
                            BusinessException.ATTR_DEF_NOT_FOUND,
                            "规格轴「$axis」选择了映射已有属性，但未指定属性编码",
                        )
                    }
                    val attrDef = attributeDefService.findByCode(targetCode)
                        ?: throw BusinessException(
                            BusinessException.ATTR_DEF_NOT_FOUND,
                            "映射的属性定义不存在: $targetCode",
                        )
                    if (attrDef.valueType == AttributeValueType.ENUM && attrDef.options.isNotEmpty()) {
                        for (sku in selectedSkus) {
                            val value = sku.specs[axis]?.trim().orEmpty()
                            if (value.isNotEmpty() && value !in attrDef.options) {
                                throw BusinessException(
                                    BusinessException.ATTR_ENUM_VALUE_INVALID,
                                    "SKU ${sku.skuCode} 的「${attrDef.name}」值「$value」不在允许选项中: ${attrDef.options}",
                                )
                            }
                        }
                    }
                    resolvedAxisToAttrCode[axis] = attrDef.code
                    attrCodesForSpu.add(attrDef.code)
                }
                SpecMappingMode.AUTO_CREATE -> {
                    val attrName = mapping.newAttributeName?.trim()?.takeIf { it.isNotEmpty() } ?: axis
                    val attrCode = buildAutoAttributeCode(attrName)
                    val existingAttr = attributeDefService.findByCode(attrCode)
                    if (existingAttr == null) {
                        attributeDefService.createAttributeDef(
                            CreateAttributeDefRequest(
                                code = attrCode,
                                name = attrName,
                                valueType = AttributeValueType.TEXT,
                                unit = "",
                                options = emptyList(),
                            ),
                        )
                        createdAttrCodes.add(attrCode)
                    }
                    resolvedAxisToAttrCode[axis] = attrCode
                    attrCodesForSpu.add(attrCode)
                }
            }
        }

        val resolvedSpuImages = imageUrls.map { AssetUrlResolver.resolveToAbsoluteUrl(it, requestOrigin) }

        spuService.createSpu(
            CreateSpuRequest(
                spuCode = spuCode,
                name = title,
                description = draft.description,
                categoryCode = categoryCode,
                brand = brand,
                images = resolvedSpuImages.joinToString(","),
                attributeGroupCodes = emptyList(),
                extraAttributeCodes = attrCodesForSpu.toList(),
            ),
        )

        val createdSkuCodes = mutableListOf<String>()
        for (sku in selectedSkus) {
            val attrs = resolvedAxisToAttrCode.entries.map { (axis, attrCode) ->
                AttributeRequest(code = attrCode, value = sku.specs[axis]?.trim().orEmpty())
            }
            val resolvedSkuImages = sku.imageUrl
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { AssetUrlResolver.resolveToAbsoluteUrl(it, requestOrigin) }
                .orEmpty()
            val created = skuService.createSingleSku(
                CreateSingleSkuRequest(
                    spuCode = spuCode,
                    skuCode = sku.skuCode.trim(),
                    name = sku.name.trim(),
                    price = sku.salePrice,
                    attributes = attrs,
                    images = resolvedSkuImages,
                ),
                spuService = spuService,
            )
            createdSkuCodes.add(created.skuCode)
        }

        val now = LocalDateTime.now()
        draft.draftStatus = SourcingDraftStatus.IMPORTED
        draft.importedSpuCode = spuCode
        draft.importedSkuCodesJson = objectMapper.writeValueAsString(createdSkuCodes)
        draft.importedAt = now
        draftRepository.save(draft)

        // 发布跨域事件给 waves-purchase 幂等创建/复用供应商与 SkuSupplier 货源绑定
        val supplierSummary = draftService.readSupplier(draft.supplierJson)
        val priceTiers = draftService.readPriceTiers(draft.priceTiersJson)
        val importedEvent = SourcingDraftImported(
            aggregateId = draft.draftCode,
            payload = SourcingDraftImportedPayload(
                draftCode = draft.draftCode,
                sourcePlatform = draft.sourcePlatform,
                sourceOfferId = draft.sourceOfferId,
                sourceUrl = draft.sourceUrl,
                spuCode = spuCode,
                title = title,
                currency = draft.currency,
                minOrderQuantity = draft.minOrderQuantity,
                shippingFeeCny = draft.shippingFeeCny,
                dropshippingSupported = draft.dropshippingSupported,
                supplier = SourcingSupplierPayload(
                    companyName = supplierSummary.companyName?.trim().orEmpty(),
                    memberId = supplierSummary.memberId?.trim()?.takeIf { it.isNotEmpty() },
                    shopUrl = supplierSummary.shopUrl?.trim()?.takeIf { it.isNotEmpty() },
                    shipsFrom = supplierSummary.shipsFrom?.trim()?.takeIf { it.isNotEmpty() },
                    isFactory = supplierSummary.isFactory,
                    isTrustPassMember = supplierSummary.isTrustPassMember,
                ),
                priceTiers = priceTiers.map {
                    SourcingPriceTierPayload(
                        minQuantity = it.minQuantity,
                        maxQuantity = it.maxQuantity,
                        price = it.price,
                    )
                },
                skus = selectedSkus.map {
                    SourcingImportedSkuPayload(
                        skuCode = it.skuCode.trim(),
                        skuName = it.name.trim(),
                        sourceSkuId = it.sourceSkuId?.trim()?.takeIf { s -> s.isNotEmpty() },
                        costPriceCny = it.costPriceCny,
                        sourceStock = it.sourceStock,
                    )
                },
            ),
        )
        publishEvent(importedEvent)

        return SourcingImportResponse(
            draftCode = draft.draftCode,
            spuCode = spuCode,
            skuCodes = createdSkuCodes,
            createdAttributeCodes = createdAttrCodes,
            imageCount = imageUrls.size,
            importedAt = now,
        )
    }

    private fun publishEvent(event: SourcingDraftImported) {
        if (eventPublisher.isTransactional || !TransactionSynchronizationManager.isSynchronizationActive()) {
            runCatching { eventPublisher.publish(event) }
                .onFailure { log.warn("发布 SourcingDraftImported 失败: key={}, {}", event.aggregateId, it.message) }
        } else {
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    override fun afterCommit() {
                        runCatching { eventPublisher.publish(event) }
                            .onFailure { log.warn("提交后发布 SourcingDraftImported 失败: key={}, {}", event.aggregateId, it.message) }
                    }
                },
            )
        }
    }

    private fun ensureDefaultMappings(
        explicitMappings: List<SpecMappingDto>,
        selectedSkus: List<SourcingSkuDraftDto>,
    ): List<SpecMappingDto> {
        val byAxis = LinkedHashMap<String, SpecMappingDto>()
        explicitMappings.forEach { m ->
            val key = m.sourceAxisName.trim()
            if (key.isNotEmpty()) {
                byAxis[key] = m
            }
        }
        selectedSkus.forEach { sku ->
            sku.specs.keys.forEach { axis ->
                val key = axis.trim()
                if (key.isNotEmpty() && !byAxis.containsKey(key)) {
                    byAxis[key] = SpecMappingDto(
                        sourceAxisName = key,
                        mode = SpecMappingMode.AUTO_CREATE,
                        newAttributeName = key,
                    )
                }
            }
        }
        return byAxis.values.toList()
    }

    companion object {
        fun buildAutoAttributeCode(axisName: String): String {
            val hash = LocalMockMediaUploader.sha256Hex(axisName.trim().lowercase().toByteArray(StandardCharsets.UTF_8))
                .take(8)
                .uppercase()
            return "ATTR_SRC_$hash"
        }
    }
}
