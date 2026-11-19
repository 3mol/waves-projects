package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.*
import cc.miaooo.waves.goods.entity.Spu
import cc.miaooo.waves.goods.repository.SpuRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class SpuService(
    private val spuRepository: SpuRepository,
    private val categoryService: CategoryService,
    private val attributeDefService: AttributeDefService,
    private val attributeGroupService: AttributeGroupService,
    private val skuService: SkuService
) {

    fun createSpu(request: CreateSpuRequest): SpuResponse {
        if (spuRepository.existsBySpuCode(request.spuCode)) {
            throw BusinessException(BusinessException.SPU_CODE_DUPLICATE, "SPU编码已存在: ${request.spuCode}")
        }
        if (!categoryService.existsByCode(request.categoryCode)) {
            throw BusinessException(BusinessException.CATEGORY_NOT_FOUND, "分类不存在: ${request.categoryCode}")
        }

        val spu = Spu().apply {
            spuCode = request.spuCode
            name = request.name
            description = request.description
            categoryCode = request.categoryCode
            brand = request.brand
            images = request.images
            attributeGroupCodes = request.attributeGroupCodes.toMutableList()
            extraAttributeCodes = request.extraAttributeCodes.toMutableList()
        }
        spuRepository.save(spu)

        return toResponse(spu)
    }

    fun updateSpuByCode(spuCode: String, request: UpdateSpuRequest): SpuResponse {
        val spu = spuRepository.findBySpuCode(spuCode)
            ?: throw BusinessException(BusinessException.SPU_NOT_FOUND, "SPU不存在: $spuCode")
        if (!categoryService.existsByCode(request.categoryCode)) {
            throw BusinessException(BusinessException.CATEGORY_NOT_FOUND, "分类不存在: ${request.categoryCode}")
        }
        spu.apply {
            name = request.name
            description = request.description
            categoryCode = request.categoryCode
            brand = request.brand
            images = request.images
            attributeGroupCodes = request.attributeGroupCodes.toMutableList()
            extraAttributeCodes = request.extraAttributeCodes.toMutableList()
        }
        spuRepository.save(spu)
        return toResponse(spu)
    }

    fun getSpuById(id: Long): SpuDetailResponse {
        val spu = spuRepository.findById(id)
            ?: throw BusinessException(BusinessException.SPU_NOT_FOUND, "SPU不存在: $id")
        return toDetailResponse(spu)
    }

    fun getSpuByCode(spuCode: String): SpuResponse {
        val spu = spuRepository.findBySpuCode(spuCode)
            ?: throw BusinessException(BusinessException.SPU_NOT_FOUND, "SPU不存在: $spuCode")
        return toResponse(spu)
    }

    fun listSpus(pageable: Pageable): PageResponse<SpuResponse> =
        spuRepository.findAll(pageable).toResponse(::toResponse)

    fun findBySpuCode(spuCode: String): Spu? {
        return spuRepository.findBySpuCode(spuCode)
    }

    /** 批量存在性查询（SKU 导入预检查用）：返回 codes 中已存在的子集。 */
    fun findExistingSpuCodes(spuCodes: List<String>): Set<String> {
        return spuRepository.findBySpuCodeIn(spuCodes).map { it.spuCode }.toSet()
    }

    /** 模糊检索选项（导入数据源下拉用）：spuCode/name 忽略大小写 contains，limit 截断。 */
    fun searchOptions(keyword: String, limit: Int): List<SpuOptionResponse> {
        return spuRepository.searchByKeyword(keyword, limit)
            .map { SpuOptionResponse(spuCode = it.spuCode, name = it.name) }
    }

    /** 精确选项（失焦存在性校验用）：spuCode 全等匹配，无则 null。 */
    fun exactOption(spuCode: String): SpuOptionResponse? {
        if (spuCode.isBlank()) return null
        return spuRepository.findBySpuCode(spuCode.trim())
            ?.let { SpuOptionResponse(spuCode = it.spuCode, name = it.name) }
    }

    /** 批量存在性（在线表格整列校验用）：全等判定，与请求值等长同序返回。 */
    fun existenceOptions(values: List<String>): List<SpuExistenceResponse> {
        if (values.isEmpty()) return emptyList()
        // 去重后一次 IN 查询再回填，防逐值点查的 N+1
        val found = spuRepository.findBySpuCodeIn(values.map { it.trim() }.filter { it.isNotEmpty() }.distinct())
            .associateBy { it.spuCode }
        return values.map { v ->
            val spu = found[v.trim()]
            SpuExistenceResponse(value = v, exists = spu != null, name = spu?.name)
        }
    }

    fun updateStatus(id: Long, status: Int): SpuResponse {
        val spu = spuRepository.findById(id)
            ?: throw BusinessException(BusinessException.SPU_NOT_FOUND, "SPU不存在: $id")
        spu.status = status
        return toResponse(spu)
    }

    fun resolveAttributes(spu: Spu): List<ResolvedAttributeResponse> {
        val items = attributeGroupService.resolveAttributeCodes(
            spu.attributeGroupCodes, spu.extraAttributeCodes
        )
        return items.map { item ->
            val attrDef = attributeDefService.findByCode(item.attributeCode)
                ?: throw BusinessException(BusinessException.ATTR_DEF_NOT_FOUND, "属性定义不存在: ${item.attributeCode}")
            ResolvedAttributeResponse(
                code = item.attributeCode,
                name = attrDef.name,
                valueType = attrDef.valueType,
                unit = attrDef.unit,
                options = attrDef.options.toList(),
                required = item.required
            )
        }
    }

    private fun toResponse(spu: Spu): SpuResponse {
        val category = try {
            categoryService.getCategoryByCode(spu.categoryCode)
        } catch (_: BusinessException) {
            null
        }
        return SpuResponse(
            id = spu.id,
            spuCode = spu.spuCode,
            name = spu.name,
            description = spu.description,
            categoryCode = spu.categoryCode,
            categoryName = category?.name ?: "",
            brand = spu.brand,
            images = spu.images,
            status = spu.status,
            attributeGroupCodes = spu.attributeGroupCodes.toList(),
            extraAttributeCodes = spu.extraAttributeCodes.toList(),
            resolvedAttributes = resolveAttributes(spu),
            createdAt = spu.createdAt,
            updatedAt = spu.updatedAt
        )
    }

    private fun toDetailResponse(spu: Spu): SpuDetailResponse {
        val spuResp = toResponse(spu)
        val skus = skuService.listSkusBySpuCode(spu.spuCode)
        return SpuDetailResponse(
            id = spuResp.id,
            spuCode = spuResp.spuCode,
            name = spuResp.name,
            description = spuResp.description,
            categoryCode = spuResp.categoryCode,
            categoryName = spuResp.categoryName,
            brand = spuResp.brand,
            images = spuResp.images,
            status = spuResp.status,
            attributeGroupCodes = spuResp.attributeGroupCodes,
            extraAttributeCodes = spuResp.extraAttributeCodes,
            resolvedAttributes = spuResp.resolvedAttributes,
            skus = skus,
            createdAt = spuResp.createdAt,
            updatedAt = spuResp.updatedAt
        )
    }

}
