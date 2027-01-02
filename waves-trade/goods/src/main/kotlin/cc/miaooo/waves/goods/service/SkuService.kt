package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.SkuType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.*
import cc.miaooo.waves.goods.entity.AttributeTriple
import cc.miaooo.waves.goods.entity.BundleComponent
import cc.miaooo.waves.goods.entity.Sku
import cc.miaooo.waves.goods.repository.SkuRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class SkuService(
    private val skuRepository: SkuRepository,
    private val attributeDefService: AttributeDefService,
    private val attributeGroupService: AttributeGroupService
) {

    fun createSingleSku(request: CreateSingleSkuRequest, spuService: SpuService): SkuResponse {
        val spu = spuService.findBySpuCode(request.spuCode)
        // 保存前校验：与导入预检查（validateBatch）共用同一规则实现，
        // 保证「预检查通过 → 保存不被同规则拒绝」，规则只此一处（DRY）
        createSkuViolation(
            skuCode = request.skuCode,
            spuCode = request.spuCode,
            existingSkuCodes = if (skuRepository.existsBySkuCode(request.skuCode)) setOf(request.skuCode) else emptySet(),
            existingSpuCodes = if (spu != null) setOf(request.spuCode) else emptySet(),
        )?.let { throw BusinessException(it.code, it.message) }
        val existingSpu = requireNotNull(spu) // 上一步已校验 spuCode 存在，此处仅兜底

        val resolvedItems = attributeGroupService.resolveAttributeCodes(
            existingSpu.attributeGroupCodes, existingSpu.extraAttributeCodes
        )
        val attributes = resolveAndFillAttributes(resolvedItems, request.attributes)

        val sku = Sku().apply {
            spuCode = request.spuCode
            skuCode = request.skuCode
            name = request.name
            type = SkuType.SINGLE
            price = request.price
            images = request.images.trim()
            this.attributes = attributes
        }
        skuRepository.save(sku)

        return toResponse(sku)
    }

    fun createBundleSku(request: CreateBundleSkuRequest, spuService: SpuService): SkuResponse {
        if (skuRepository.existsBySkuCode(request.skuCode)) {
            throw BusinessException(BusinessException.SKU_CODE_DUPLICATE, "SKU编码已存在: ${request.skuCode}")
        }
        spuService.findBySpuCode(request.spuCode)
            ?: throw BusinessException(BusinessException.SPU_NOT_FOUND, "SPU不存在: ${request.spuCode}")

        val componentIds = request.components.map { it.componentSkuId }.toSet()
        if (componentIds.size != request.components.size) {
            throw BusinessException(BusinessException.BUNDLE_COMPONENT_DUPLICATE, "组合品组件重复")
        }

        val components = mutableListOf<BundleComponent>()
        for (compReq in request.components) {
            val componentSku = skuRepository.findById(compReq.componentSkuId)
                ?: throw BusinessException(BusinessException.BUNDLE_COMPONENT_NOT_FOUND, "组件SKU不存在: ${compReq.componentSkuId}")
            if (componentSku.type == SkuType.BUNDLE) {
                throw BusinessException(BusinessException.BUNDLE_CANNOT_CONTAIN_BUNDLE, "不允许嵌套组合品: ${compReq.componentSkuId}")
            }
            components.add(BundleComponent(compReq.componentSkuId, compReq.quantity))
        }

        val sku = Sku().apply {
            spuCode = request.spuCode
            skuCode = request.skuCode
            name = request.name
            type = SkuType.BUNDLE
            price = request.price
            images = request.images.trim()
            bundleComponents = components
        }
        skuRepository.save(sku)

        return toResponse(sku)
    }

    fun getSkuById(id: Long): SkuResponse {
        val sku = skuRepository.findById(id)
            ?: throw BusinessException(BusinessException.SKU_NOT_FOUND, "SKU不存在: $id")
        return toResponse(sku)
    }

    fun getSkuByCode(skuCode: String): SkuResponse {
        val sku = skuRepository.findBySkuCode(skuCode)
            ?: throw BusinessException(BusinessException.SKU_NOT_FOUND, "SKU不存在: $skuCode")
        return toResponse(sku)
    }

    fun listSkus(): List<SkuResponse> {
        return skuRepository.findAll().map { toResponse(it) }
    }

    fun listSkus(pageable: org.springframework.data.domain.Pageable): PageResponse<SkuResponse> {
        return skuRepository.findAll(pageable).toResponse(::toResponse)
    }

    fun listSkusBySpuCode(spuCode: String): List<SkuSummaryResponse> {
        return skuRepository.listBySpuCode(spuCode)
            .map { SkuSummaryResponse(it.id, it.skuCode, it.name, it.type.name, it.price, it.status, it.images) }
    }

    fun listSkuDetailsBySpuCode(spuCode: String): List<SkuResponse> =
        skuRepository.listBySpuCode(spuCode).map { toResponse(it) }

    fun updatePrice(id: Long, price: java.math.BigDecimal): SkuResponse {
        val sku = skuRepository.findById(id)
            ?: throw BusinessException(BusinessException.SKU_NOT_FOUND, "SKU不存在: $id")
        sku.price = price
        return toResponse(sku)
    }

    fun updateSkuByCode(skuCode: String, request: UpdateSkuRequest, spuService: SpuService): SkuResponse {
        val sku = skuRepository.findBySkuCode(skuCode)
            ?: throw BusinessException(BusinessException.SKU_NOT_FOUND, "SKU不存在: $skuCode")
        val spu = spuService.findBySpuCode(sku.spuCode)
            ?: throw BusinessException(BusinessException.SPU_NOT_FOUND, "SPU不存在: ${sku.spuCode}")
        val resolvedItems = attributeGroupService.resolveAttributeCodes(
            spu.attributeGroupCodes, spu.extraAttributeCodes
        )
        val attributes = resolveAndFillAttributes(resolvedItems, request.attributes)
        sku.apply {
            name = request.name
            price = request.price
            images = request.images.trim()
            this.attributes = attributes
        }
        skuRepository.save(sku)
        return toResponse(sku)
    }

    fun findBySkuCode(skuCode: String): Sku? {
        return skuRepository.findBySkuCode(skuCode)
    }

    /**
     * 批量校验（导入预检查用）：不落库，逐行返回首个违规；与保存前校验共用 [createSkuViolation]。
     * 存在性按 distinct 编码一次 IN 预载，避免逐行点查的 N+1。
     */
    fun validateBatch(requests: List<CreateSingleSkuRequest>, spuService: SpuService): List<SkuValidationResponse> {
        if (requests.isEmpty()) return emptyList()
        val existingSkuCodes = skuRepository
            .findBySkuCodeIn(requests.map { it.skuCode }.filter { it.isNotBlank() }.distinct())
            .map { it.skuCode }.toSet()
        val existingSpuCodes = spuService.findExistingSpuCodes(requests.map { it.spuCode }.filter { it.isNotBlank() }.distinct())
        return requests.map { req ->
            val violation = createSkuViolation(req.skuCode, req.spuCode, existingSkuCodes, existingSpuCodes)
            SkuValidationResponse(ok = violation == null, message = violation?.message)
        }
    }

    /** 创建 SKU 的业务校验规则单点实现：返回首个违规（错误码+文案），null=通过。 */
    private fun createSkuViolation(
        skuCode: String,
        spuCode: String,
        existingSkuCodes: Set<String>,
        existingSpuCodes: Set<String>,
    ): SkuValidationViolation? = when {
        skuCode in existingSkuCodes ->
            SkuValidationViolation(BusinessException.SKU_CODE_DUPLICATE, "SKU编码已存在: $skuCode")
        spuCode !in existingSpuCodes ->
            SkuValidationViolation(BusinessException.SPU_NOT_FOUND, "SPU不存在: $spuCode")
        else -> null
    }

    private data class SkuValidationViolation(val code: Int, val message: String)

    private fun resolveAndFillAttributes(
        resolvedItems: List<cc.miaooo.waves.goods.entity.AttributeGroupItem>,
        fillValues: List<AttributeRequest>
    ): MutableList<AttributeTriple> {
        val fillMap = fillValues.associateBy { it.code }

        return resolvedItems.map { item ->
            val attrDef = attributeDefService.findByCode(item.attributeCode)
                ?: throw BusinessException(BusinessException.ATTR_DEF_NOT_FOUND, "属性定义不存在: ${item.attributeCode}")

            val filledValue = fillMap[item.attributeCode]?.value ?: ""

            if (item.required && filledValue.isBlank()) {
                throw BusinessException(BusinessException.ATTR_REQUIRED_MISSING, "必填属性缺失: ${attrDef.name}")
            }

            if (attrDef.valueType == cc.miaooo.waves.common.enum.AttributeValueType.ENUM
                && filledValue.isNotBlank()
                && attrDef.options.isNotEmpty()
                && filledValue !in attrDef.options
            ) {
                throw BusinessException(BusinessException.ATTR_ENUM_VALUE_INVALID, "枚举属性值无效: ${attrDef.name}, 可选值: ${attrDef.options}")
            }

            AttributeTriple(
                code = item.attributeCode,
                name = attrDef.name,
                value = filledValue,
                unit = attrDef.unit,
                valueType = attrDef.valueType
            )
        }.toMutableList()
    }

    private fun toResponse(sku: Sku): SkuResponse {
        val attrResponses = sku.attributes.map { attr ->
            AttributeTripleResponse(attr.code, attr.name, attr.value, attr.unit, attr.valueType)
        }

        val componentResponses = if (sku.type == SkuType.BUNDLE) {
            sku.bundleComponents.map { comp ->
                val componentSku = skuRepository.findById(comp.componentSkuId)
                BundleComponentResponse(
                    componentSkuId = comp.componentSkuId,
                    componentSkuCode = componentSku?.skuCode ?: "",
                    componentSkuName = componentSku?.name ?: "",
                    quantity = comp.quantity
                )
            }
        } else null

        return SkuResponse(
            id = sku.id,
            spuCode = sku.spuCode,
            skuCode = sku.skuCode,
            name = sku.name,
            type = sku.type,
            price = sku.price,
            status = sku.status,
            attributes = attrResponses,
            components = componentResponses,
            images = sku.images,
            createdAt = sku.createdAt,
            updatedAt = sku.updatedAt,
        )
    }

}
