package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.*
import cc.miaooo.waves.goods.entity.AttributeTriple
import cc.miaooo.waves.goods.entity.Goods
import cc.miaooo.waves.goods.repository.GoodsRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class GoodsService(
    private val goodsRepository: GoodsRepository,
    private val attributeDefService: AttributeDefService,
    private val attributeGroupService: AttributeGroupService,
    private val skuService: SkuService
) {

    fun createGoods(request: CreateGoodsRequest): GoodsResponse {
        if (goodsRepository.existsByPlatformSku(request.platformSku)) {
            throw BusinessException(BusinessException.PLATFORM_SKU_DUPLICATE, "平台SKU已存在: ${request.platformSku}")
        }
        if (request.relatedSkuCode != null) {
            skuService.findBySkuCode(request.relatedSkuCode)
                ?: throw BusinessException(BusinessException.SKU_NOT_FOUND, "关联SKU不存在: ${request.relatedSkuCode}")
        }

        val productItems = attributeGroupService.resolveAttributeCodes(
            request.productAttributeGroupCodes, request.extraProductAttributeCodes
        )
        val productAttrs = resolveAndFillAttributes(productItems, request.productAttributes)

        val platformItems = attributeGroupService.resolveAttributeCodes(
            request.platformAttributeGroupCodes, request.extraPlatformAttributeCodes
        )
        val platformAttrs = resolveAndFillAttributes(platformItems, request.platformAttributes)

        val goods = Goods().apply {
            platformSku = request.platformSku
            relatedSkuCode = request.relatedSkuCode
            salesId = request.salesId
            name = request.name
            salesStatus = request.salesStatus
            salesPlatform = request.salesPlatform
            productAttributeGroupCodes = request.productAttributeGroupCodes.toMutableList()
            extraProductAttributeCodes = request.extraProductAttributeCodes.toMutableList()
            this.productAttributes = productAttrs
            platformAttributeGroupCodes = request.platformAttributeGroupCodes.toMutableList()
            extraPlatformAttributeCodes = request.extraPlatformAttributeCodes.toMutableList()
            this.platformAttributes = platformAttrs
        }
        goodsRepository.save(goods)

        return toResponse(goods)
    }

    fun getGoodsById(id: Long): GoodsResponse {
        val goods = goodsRepository.findById(id)
            ?: throw BusinessException(BusinessException.GOODS_NOT_FOUND, "商品不存在: $id")
        return toResponse(goods)
    }

    fun listGoods(pageable: Pageable): PageResponse<GoodsResponse> =
        goodsRepository.findAll(pageable).toResponse(::toResponse)

    fun listGoodsBySkuCode(skuCode: String): List<GoodsResponse> {
        return goodsRepository.listByRelatedSkuCode(skuCode).map { toResponse(it) }
    }

    fun listOnSale(): List<GoodsResponse> {
        return goodsRepository.listBySalesStatus(SalesStatus.ON_SALE).map { toResponse(it) }
    }

    fun findByPlatformSku(platformSku: String): GoodsResponse {
        val goods = goodsRepository.findByPlatformSku(platformSku)
            ?: throw BusinessException(BusinessException.GOODS_NOT_FOUND, "商品不存在: $platformSku")
        return toResponse(goods)
    }

    fun updateStatus(id: Long, salesStatus: SalesStatus): GoodsResponse {
        val goods = goodsRepository.findById(id)
            ?: throw BusinessException(BusinessException.GOODS_NOT_FOUND, "商品不存在: $id")
        if (salesStatus == SalesStatus.ON_SALE && goods.relatedSkuCode.isNullOrBlank()) {
            throw BusinessException(
                BusinessException.GOODS_ON_SALE_REQUIRES_SKU,
                "上架前必须关联产品 SKU: ${goods.platformSku}"
            )
        }
        goods.salesStatus = salesStatus
        return toResponse(goods)
    }

    fun linkSku(id: Long, skuCode: String): GoodsResponse {
        val goods = goodsRepository.findById(id)
            ?: throw BusinessException(BusinessException.GOODS_NOT_FOUND, "商品不存在: $id")
        skuService.findBySkuCode(skuCode)
            ?: throw BusinessException(BusinessException.SKU_NOT_FOUND, "关联SKU不存在: $skuCode")
        goods.relatedSkuCode = skuCode
        return toResponse(goods)
    }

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
            updatedAt = goods.updatedAt
        )
    }

}
