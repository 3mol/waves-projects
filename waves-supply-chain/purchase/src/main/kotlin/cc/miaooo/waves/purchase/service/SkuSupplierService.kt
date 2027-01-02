package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.event.SourcingDraftImportedPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.purchase.dto.SkuQuoteBatchRequest
import cc.miaooo.waves.purchase.dto.SkuQuoteBatchResponse
import cc.miaooo.waves.purchase.dto.SkuQuoteItemResponse
import cc.miaooo.waves.purchase.dto.SkuSupplierResponse
import cc.miaooo.waves.purchase.dto.SupplierPriceTierDto
import cc.miaooo.waves.purchase.dto.UpsertSkuSupplierRequest
import cc.miaooo.waves.purchase.entity.SkuSupplier
import cc.miaooo.waves.purchase.repository.SkuSupplierRepository
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal

@Service
@Transactional
class SkuSupplierService(
    private val skuSupplierRepository: SkuSupplierRepository,
    private val supplierService: SupplierService,
) {

    private val log = LoggerFactory.getLogger(javaClass)
    private val objectMapper: ObjectMapper = jacksonObjectMapper()

    fun upsert(request: UpsertSkuSupplierRequest): SkuSupplierResponse {
        val normSku = request.skuCode.trim()
        val normSup = request.supplierCode.trim()
        if (normSku.isEmpty()) {
            throw BusinessException(BusinessException.SKU_SUPPLIER_INVALID, "SKU 编码不能为空")
        }
        val supplier = supplierService.findByCode(normSup)
            ?: throw BusinessException(BusinessException.SUPPLIER_NOT_FOUND, "供应商不存在: $normSup")
        if (request.unitPrice < BigDecimal.ZERO) {
            throw BusinessException(BusinessException.SKU_SUPPLIER_INVALID, "采购单价不能为负数")
        }
        if (request.minOrderQuantity < 1) {
            throw BusinessException(BusinessException.SKU_SUPPLIER_INVALID, "最小起订量必须大于等于 1")
        }
        if (request.status != 0 && request.status != 1) {
            throw BusinessException(BusinessException.SKU_SUPPLIER_INVALID, "status 必须为 0 或 1")
        }
        val cleanTiers = normalizeAndValidateTiers(request.priceTiers)
        val existingSiblings = skuSupplierRepository.listBySkuCode(normSku)
        val existing = skuSupplierRepository.findBySkuCodeAndSupplierCode(normSku, normSup)
        val otherEnabledExists = existingSiblings.any { it.id != existing?.id && it.status == 1 }
        val otherDefaultExists = existingSiblings.any { it.id != existing?.id && it.isDefault && it.status == 1 }

        val targetDefault = when {
            request.status == 0 -> false
            request.isDefault -> true
            existing != null && existing.isDefault -> true
            !otherEnabledExists && !otherDefaultExists -> true
            else -> false
        }

        val entity = (existing ?: SkuSupplier()).apply {
            skuCode = normSku
            supplierCode = normSup
            sourcePlatform = request.sourcePlatform.trim().lowercase().ifEmpty { "1688" }
            sourceOfferId = request.sourceOfferId.trim()
            sourceSkuId = request.sourceSkuId.trim()
            sourceUrl = request.sourceUrl.trim()
            currencyCode = request.currencyCode.trim().uppercase().ifEmpty { "CNY" }
            unitPrice = request.unitPrice
            priceTiersJson = objectMapper.writeValueAsString(cleanTiers)
            minOrderQuantity = request.minOrderQuantity
            leadTimeDays = request.leadTimeDays
            shippingFee = request.shippingFee
            isDefault = targetDefault
            status = request.status
            remark = request.remark.trim()
        }
        val saved = skuSupplierRepository.save(entity)
        if (saved.isDefault) {
            clearOtherDefaults(normSku, saved.id)
        }
        return toResponse(saved, supplier.name)
    }

    fun setDefault(id: Long): SkuSupplierResponse {
        val target = skuSupplierRepository.findById(id)
            ?: throw BusinessException(BusinessException.SKU_SUPPLIER_NOT_FOUND, "SKU 货源绑定不存在: $id")
        if (target.status != 1) {
            throw BusinessException(BusinessException.SKU_SUPPLIER_INVALID, "停用状态的货源绑定不能设为默认")
        }
        target.isDefault = true
        val saved = skuSupplierRepository.save(target)
        clearOtherDefaults(saved.skuCode, saved.id)
        return toResponse(saved)
    }

    fun deleteById(id: Long) {
        val target = skuSupplierRepository.findById(id)
            ?: throw BusinessException(BusinessException.SKU_SUPPLIER_NOT_FOUND, "SKU 货源绑定不存在: $id")
        val skuCode = target.skuCode
        val wasDefault = target.isDefault
        skuSupplierRepository.deleteById(id)
        if (wasDefault) {
            val replacement = skuSupplierRepository.listBySkuCode(skuCode).firstOrNull { it.status == 1 }
            if (replacement != null) {
                replacement.isDefault = true
                skuSupplierRepository.save(replacement)
            }
        }
    }

    @Transactional(readOnly = true)
    fun listBySkuCode(skuCode: String): List<SkuSupplierResponse> =
        skuSupplierRepository.listBySkuCode(skuCode).map { toResponse(it) }

    @Transactional(readOnly = true)
    fun listBySupplierCode(supplierCode: String): List<SkuSupplierResponse> =
        skuSupplierRepository.listBySupplierCode(supplierCode).map { toResponse(it) }

    @Transactional(readOnly = true)
    fun search(
        skuCode: String?,
        supplierCode: String?,
        keyword: String?,
        pageable: Pageable,
    ): PageResponse<SkuSupplierResponse> =
        skuSupplierRepository.search(skuCode, supplierCode, keyword, pageable).toResponse { toResponse(it) }

    /**
     * 批量解析 SKU 默认/指定供应商与阶梯采购价。
     */
    @Transactional(readOnly = true)
    fun quote(request: SkuQuoteBatchRequest): SkuQuoteBatchResponse {
        val results = mutableListOf<SkuQuoteItemResponse>()
        val unbound = linkedSetOf<String>()

        for (item in request.items) {
            val normSku = item.skuCode.trim()
            val reqQty = item.quantity.coerceAtLeast(1)
            val binding = resolveBinding(normSku, item.supplierCode)
            if (binding == null) {
                unbound.add(normSku)
                results.add(SkuQuoteItemResponse(skuCode = normSku, quantity = reqQty, effectiveQuantity = reqQty, matched = false))
                continue
            }
            val (unitPrice, matchedTier) = resolveUnitPrice(binding, reqQty)
            val supplierName = supplierService.findByCode(binding.supplierCode)?.name ?: binding.supplierCode
            results.add(
                SkuQuoteItemResponse(
                    skuCode = normSku,
                    quantity = reqQty,
                    effectiveQuantity = reqQty,
                    matched = true,
                    supplierCode = binding.supplierCode,
                    supplierName = supplierName,
                    sourcePlatform = binding.sourcePlatform,
                    sourceUrl = binding.sourceUrl,
                    currencyCode = binding.currencyCode,
                    baseUnitPrice = binding.unitPrice,
                    resolvedUnitPrice = unitPrice,
                    matchedTier = matchedTier,
                    minOrderQuantity = binding.minOrderQuantity,
                    belowMoq = reqQty < binding.minOrderQuantity,
                    isDefault = binding.isDefault,
                    shippingFee = binding.shippingFee,
                ),
            )
        }
        return SkuQuoteBatchResponse(items = results, unboundSkuCodes = unbound.toList())
    }

    /**
     * 消费 `SourcingDraftImported` 事件：幂等创建/复用 1688 供应商并绑定每个入库 SKU。
     * 若 SKU 已被人工设为其他默认供应商，则保留人工默认设置，不强制覆盖。
     */
    fun syncFromSourcingImported(payload: SourcingDraftImportedPayload) {
        if (payload.skus.isEmpty()) {
            log.info("SourcingDraftImported 无 SKU，跳过货源绑定: draftCode={}", payload.draftCode)
            return
        }
        val supplier = supplierService.findOrCreateFromSourcing(payload.supplier, payload.sourcePlatform)
        val tiers = payload.priceTiers.map {
            SupplierPriceTierDto(
                minQuantity = it.minQuantity.coerceAtLeast(1),
                maxQuantity = it.maxQuantity,
                price = it.price.max(BigDecimal.ZERO),
            )
        }
        val moq = (payload.minOrderQuantity ?: 1).coerceAtLeast(1)
        val currency = payload.currency.trim().uppercase().ifEmpty { "CNY" }
        val platform = payload.sourcePlatform.trim().lowercase().ifEmpty { "1688" }

        for (sku in payload.skus) {
            val skuCode = sku.skuCode.trim()
            if (skuCode.isEmpty()) continue
            val existing = skuSupplierRepository.findBySkuCodeAndSupplierCode(skuCode, supplier.code)
            val siblings = skuSupplierRepository.listBySkuCode(skuCode)
            val otherDefaultExists = siblings.any { it.id != existing?.id && it.isDefault && it.status == 1 }
            val isDefault = existing?.isDefault ?: !otherDefaultExists

            upsert(
                UpsertSkuSupplierRequest(
                    skuCode = skuCode,
                    supplierCode = supplier.code,
                    sourcePlatform = platform,
                    sourceOfferId = payload.sourceOfferId,
                    sourceSkuId = sku.sourceSkuId.orEmpty(),
                    sourceUrl = payload.sourceUrl,
                    currencyCode = currency,
                    unitPrice = sku.costPriceCny.max(BigDecimal.ZERO),
                    priceTiers = tiers,
                    minOrderQuantity = moq,
                    shippingFee = payload.shippingFeeCny,
                    isDefault = isDefault,
                    status = 1,
                    remark = "来自采集草稿 ${payload.draftCode}",
                ),
            )
        }
        log.info(
            "已完成采集草稿货源绑定: draftCode={}, supplierCode={}, skuCount={}",
            payload.draftCode, supplier.code, payload.skus.size,
        )
    }

    internal fun resolveBinding(skuCode: String, requestedSupplierCode: String?): SkuSupplier? {
        val normSup = requestedSupplierCode?.trim().orEmpty()
        if (normSup.isNotEmpty()) {
            return skuSupplierRepository.findBySkuCodeAndSupplierCode(skuCode, normSup)
                ?.takeIf { it.status == 1 }
        }
        val enabled = skuSupplierRepository.listBySkuCode(skuCode).filter { it.status == 1 }
        return enabled.firstOrNull { it.isDefault } ?: enabled.firstOrNull()
    }

    internal fun resolveUnitPrice(binding: SkuSupplier, quantity: Int): Pair<BigDecimal, SupplierPriceTierDto?> {
        val tiers = readPriceTiers(binding.priceTiersJson)
        val matched = tiers
            .filter { quantity >= it.minQuantity && (it.maxQuantity == null || quantity <= it.maxQuantity) }
            .maxByOrNull { it.minQuantity }
        return if (matched != null) {
            matched.price to matched
        } else {
            binding.unitPrice to null
        }
    }

    internal fun readPriceTiers(json: String): List<SupplierPriceTierDto> =
        runCatching {
            objectMapper.readValue(json, object : TypeReference<List<SupplierPriceTierDto>>() {})
        }.getOrDefault(emptyList())

    private fun normalizeAndValidateTiers(raw: List<SupplierPriceTierDto>): List<SupplierPriceTierDto> {
        val sorted = raw.sortedBy { it.minQuantity }
        for (tier in sorted) {
            if (tier.minQuantity < 1) {
                throw BusinessException(BusinessException.SKU_SUPPLIER_INVALID, "阶梯价起订量必须大于等于 1")
            }
            if (tier.maxQuantity != null && tier.maxQuantity < tier.minQuantity) {
                throw BusinessException(BusinessException.SKU_SUPPLIER_INVALID, "阶梯价上限不能小于起订量")
            }
            if (tier.price < BigDecimal.ZERO) {
                throw BusinessException(BusinessException.SKU_SUPPLIER_INVALID, "阶梯价单价不能为负数")
            }
        }
        return sorted
    }

    private fun clearOtherDefaults(skuCode: String, keepId: Long?) {
        skuSupplierRepository.listBySkuCode(skuCode)
            .filter { it.id != keepId && it.isDefault }
            .forEach {
                it.isDefault = false
                skuSupplierRepository.save(it)
            }
    }

    private fun toResponse(entity: SkuSupplier, supplierNameOverride: String? = null): SkuSupplierResponse {
        val supName = supplierNameOverride
            ?: supplierService.findByCode(entity.supplierCode)?.name
            ?: entity.supplierCode
        return SkuSupplierResponse(
            id = entity.id,
            skuCode = entity.skuCode,
            supplierCode = entity.supplierCode,
            supplierName = supName,
            sourcePlatform = entity.sourcePlatform,
            sourceOfferId = entity.sourceOfferId,
            sourceSkuId = entity.sourceSkuId,
            sourceUrl = entity.sourceUrl,
            currencyCode = entity.currencyCode,
            unitPrice = entity.unitPrice,
            priceTiers = readPriceTiers(entity.priceTiersJson),
            minOrderQuantity = entity.minOrderQuantity,
            leadTimeDays = entity.leadTimeDays,
            shippingFee = entity.shippingFee,
            isDefault = entity.isDefault,
            status = entity.status,
            remark = entity.remark,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
        )
    }
}
