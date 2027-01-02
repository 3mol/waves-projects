package cc.miaooo.waves.goods.sourcing.service

import cc.miaooo.waves.goods.sourcing.dto.PriceTierDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingAttributeDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingSkuDraftDto
import cc.miaooo.waves.goods.sourcing.dto.SpecMappingDto
import cc.miaooo.waves.goods.sourcing.dto.SupplierSummaryDto
import cc.miaooo.waves.goods.sourcing.dto.VariantOptionDto
import cc.miaooo.waves.goods.sourcing.entity.SpecMappingMode
import com.fasterxml.jackson.databind.JsonNode
import java.math.BigDecimal

sealed interface Normalized1688Row {
    data class ErrorRow(
        val offerId: String?,
        val errorCode: String,
        val errorMessage: String,
    ) : Normalized1688Row

    data class ProductRow(
        val offerId: String,
        val sourceUrl: String,
        val title: String,
        val titleTranslated: String?,
        val description: String,
        val brand: String,
        val mainImageUrls: List<String>,
        val detailImageUrls: List<String>,
        val currency: String,
        val priceType: String?,
        val priceMin: BigDecimal?,
        val priceMax: BigDecimal?,
        val minOrderQuantity: Int?,
        val unitWeightKg: BigDecimal?,
        val shippingFeeCny: BigDecimal?,
        val dropshippingSupported: Boolean?,
        val priceTiers: List<PriceTierDto>,
        val supplier: SupplierSummaryDto,
        val attributes: List<SourcingAttributeDto>,
        val variantOptions: List<VariantOptionDto>,
        val specMappings: List<SpecMappingDto>,
        val skuDrafts: List<SourcingSkuDraftDto>,
        val rawPayloadJson: String,
    ) : Normalized1688Row
}

/**
 * 纯函数 Apify `scrapewise/alibaba-1688-scraper` 报文解析器：
 * - 兼容 `skuDetails[].options` 的对象（`{"颜色":"黑"}`）与数组（`[{"name"/"axis"/"key":"颜色","value":"黑"}]`）双形态；
 * - 兼容 `quantity_tiers` 下单 SKU 价为 null 的兜底链；
 * - 实现 `skuDetails[]` → `variants[]` → 单品 `Default` 三级 SKU 兜底。
 */
object Apify1688Normalizer {

    fun normalize(node: JsonNode): Normalized1688Row {
        val type = node.textOrNull("type")?.lowercase()
        val errorCode = node.textOrNull("errorCode")
        val offerId = node.textOrNull("offerId")
            ?: node.textOrNull("url")?.let { OfferUrlParser.extractOfferId(it) }

        if (type == "error" || !errorCode.isNullOrBlank()) {
            return Normalized1688Row.ErrorRow(
                offerId = offerId,
                errorCode = errorCode ?: "UPSTREAM_ERROR",
                errorMessage = node.textOrNull("error") ?: node.textOrNull("message") ?: "采集返回错误行",
            )
        }
        if (offerId.isNullOrBlank()) {
            return Normalized1688Row.ErrorRow(
                offerId = null,
                errorCode = "MISSING_OFFER_ID",
                errorMessage = "返回结果缺少 offerId",
            )
        }

        val sourceUrl = node.textOrNull("url") ?: OfferUrlParser.canonicalUrl(offerId)
        val title = node.textOrNull("title") ?: "1688商品 $offerId"
        val titleTranslated = node.textOrNull("titleTranslated")
        val description = node.textOrNull("descriptionText") ?: ""
        val currency = node.textOrNull("currency") ?: "CNY"
        val priceType = node.textOrNull("priceType")
        val priceTiers = parsePriceTiers(node.path("priceTiers"))
        val cardPrice = node.decimalOrNull("price")
        val priceMin = node.decimalOrNull("priceMin") ?: priceTiers.minOfOrNull { it.price } ?: cardPrice
        val priceMax = node.decimalOrNull("priceMax") ?: priceTiers.maxOfOrNull { it.price } ?: cardPrice
        val fallbackPrice = priceTiers.firstOrNull()?.price ?: cardPrice ?: priceMin ?: BigDecimal.ZERO

        val attributes = parseAttributes(node.path("attributes"))
        val brand = extractBrand(attributes)
        val mainImageUrls = parseMainImages(node)
        val detailImageUrls = parseStringArray(node.path("descriptionImages"))
        val supplier = parseSupplier(node)
        val variantOptions = parseVariantOptions(node.path("variantOptions"))
        val skuDrafts = parseSkuDrafts(node, offerId, fallbackPrice, variantOptions)
        val specMappings = buildSpecMappings(variantOptions, skuDrafts)

        return Normalized1688Row.ProductRow(
            offerId = offerId,
            sourceUrl = sourceUrl,
            title = title,
            titleTranslated = titleTranslated,
            description = description,
            brand = brand,
            mainImageUrls = mainImageUrls,
            detailImageUrls = detailImageUrls,
            currency = currency,
            priceType = priceType,
            priceMin = priceMin,
            priceMax = priceMax,
            minOrderQuantity = node.intOrNull("minOrderQuantity"),
            unitWeightKg = node.decimalOrNull("unitWeightKg"),
            shippingFeeCny = node.decimalOrNull("shippingFeeCny"),
            dropshippingSupported = node.boolOrNull("dropshippingSupported"),
            priceTiers = priceTiers,
            supplier = supplier,
            attributes = attributes,
            variantOptions = variantOptions,
            specMappings = specMappings,
            skuDrafts = skuDrafts,
            rawPayloadJson = node.toString(),
        )
    }

    private fun parsePriceTiers(node: JsonNode): List<PriceTierDto> {
        if (!node.isArray) return emptyList()
        return node.mapNotNull { tier ->
            val price = tier.decimalOrNull("price") ?: return@mapNotNull null
            PriceTierDto(
                minQuantity = tier.intOrNull("minQuantity") ?: 1,
                maxQuantity = tier.intOrNull("maxQuantity"),
                price = price,
            )
        }
    }

    private fun parseAttributes(node: JsonNode): List<SourcingAttributeDto> {
        if (!node.isArray) return emptyList()
        return node.mapNotNull { attr ->
            val name = attr.textOrNull("name") ?: return@mapNotNull null
            val value = attr.textOrNull("value") ?: ""
            SourcingAttributeDto(
                name = name,
                value = value,
                nameTranslated = attr.textOrNull("nameTranslated"),
                valueTranslated = attr.textOrNull("valueTranslated"),
            )
        }
    }

    private fun extractBrand(attributes: List<SourcingAttributeDto>): String =
        attributes.firstOrNull {
            val n = it.name.trim()
            n.equals("品牌", ignoreCase = true) || n.equals("brand", ignoreCase = true)
        }?.value?.trim()?.take(128).orEmpty()

    private fun parseMainImages(node: JsonNode): List<String> {
        val ordered = LinkedHashSet<String>()
        node.textOrNull("imageUrl")?.let { ordered.add(it) }
        ordered.addAll(parseStringArray(node.path("images")))
        return ordered.toList()
    }

    private fun parseStringArray(node: JsonNode): List<String> {
        if (!node.isArray) return emptyList()
        val ordered = LinkedHashSet<String>()
        for (el in node) {
            val text = el.asText("").trim()
            if (text.isNotEmpty()) {
                ordered.add(text)
            }
        }
        return ordered.toList()
    }

    private fun parseSupplier(node: JsonNode): SupplierSummaryDto {
        val sup = node.path("supplier")
        val scoresNode = sup.path("scores")
        val scores = LinkedHashMap<String, BigDecimal>()
        if (scoresNode.isObject) {
            scoresNode.fields().forEach { (k, v) ->
                if (v.isNumber) {
                    scores[k] = v.decimalValue()
                }
            }
        }
        return SupplierSummaryDto(
            companyName = sup.textOrNull("companyName") ?: node.textOrNull("supplier.companyName"),
            companyNameTranslated = sup.textOrNull("companyNameTranslated") ?: node.textOrNull("supplier.companyNameTranslated"),
            memberId = sup.textOrNull("memberId") ?: node.textOrNull("supplier.memberId"),
            shopUrl = sup.textOrNull("shopUrl") ?: node.textOrNull("supplier.shopUrl"),
            businessType = sup.textOrNull("businessType") ?: node.textOrNull("supplier.businessType"),
            isFactory = sup.boolOrNull("isFactory") ?: node.boolOrNull("supplier.isFactory"),
            badge = sup.textOrNull("badge") ?: node.textOrNull("supplier.badge"),
            trustPassYears = sup.intOrNull("trustPassYears") ?: node.intOrNull("supplier.trustPassYears"),
            isTrustPassMember = sup.boolOrNull("isTrustPassMember") ?: node.boolOrNull("supplier.isTrustPassMember"),
            province = sup.textOrNull("province") ?: node.textOrNull("province"),
            city = sup.textOrNull("city") ?: node.textOrNull("city"),
            shipsFrom = node.textOrNull("shipsFrom"),
            repurchaseRatePercent = node.decimalOrNull("repurchaseRatePercent"),
            scores = scores,
        )
    }

    private fun parseVariantOptions(node: JsonNode): List<VariantOptionDto> {
        if (!node.isArray) return emptyList()
        return node.mapNotNull { opt ->
            val name = opt.textOrNull("name") ?: return@mapNotNull null
            VariantOptionDto(
                name = name,
                values = parseStringArray(opt.path("values")),
                nameTranslated = opt.textOrNull("nameTranslated"),
                valuesTranslated = parseStringArray(opt.path("valuesTranslated")),
            )
        }
    }

    private fun parseSkuDrafts(
        node: JsonNode,
        offerId: String,
        fallbackPrice: BigDecimal,
        variantOptions: List<VariantOptionDto>,
    ): List<SourcingSkuDraftDto> {
        val skuDetails = node.path("skuDetails")
        if (skuDetails.isArray && skuDetails.size() > 0) {
            return skuDetails.mapIndexed { idx, sku ->
                val specs = parseSkuOptions(sku.path("options"))
                val costPrice = sku.decimalOrNull("discountPrice")
                    ?: sku.decimalOrNull("price")
                    ?: fallbackPrice
                val stock = sku.intOrNull("stock")
                val skuName = sku.textOrNull("name")
                    ?: specs.values.takeIf { it.isNotEmpty() }?.joinToString(" / ")
                    ?: "规格 ${idx + 1}"
                val img = sku.textOrNull("imageUrl")
                SourcingSkuDraftDto(
                    sourceSkuId = sku.textOrNull("skuId") ?: sku.textOrNull("specId") ?: "${idx + 1}",
                    skuCode = "SKU-1688-$offerId-${idx + 1}",
                    name = skuName,
                    type = "SINGLE",
                    specs = specs,
                    costPriceCny = costPrice,
                    salePrice = costPrice,
                    sourceStock = stock,
                    selected = stock == null || stock > 0,
                    imageUrl = img,
                    sourceImageUrl = img,
                )
            }
        }

        val variants = node.path("variants")
        val variantImageByName = LinkedHashMap<String, String>()
        if (variants.isArray) {
            for (variant in variants) {
                val vName = variant.textOrNull("name") ?: continue
                val img = variant.textOrNull("imageUrl")
                if (!img.isNullOrBlank()) {
                    variantImageByName[vName] = img
                }
            }
        }

        // 真实样本中 variants[] 可能仅包含带配图的子集，而 variantOptions[] 才包含全部规格值。
        val nonEmptyAxes = variantOptions.filter { it.name.isNotBlank() && it.values.isNotEmpty() }
        if (nonEmptyAxes.isNotEmpty()) {
            val combos = expandOptionCombinations(nonEmptyAxes, MAX_VARIANT_COMBINATIONS)
            val drafts = mutableListOf<SourcingSkuDraftDto>()
            val matchedVariantNames = mutableSetOf<String>()

            combos.forEachIndexed { idx, specs ->
                val skuName = specs.values.joinToString(" / ")
                val matchedEntry = variantImageByName.entries.firstOrNull { (vName, _) ->
                    vName == skuName || specs.values.any { it == vName }
                }
                if (matchedEntry != null) {
                    matchedVariantNames.add(matchedEntry.key)
                }
                val img = matchedEntry?.value
                drafts.add(
                    SourcingSkuDraftDto(
                        sourceSkuId = "opt-${idx + 1}",
                        skuCode = "SKU-1688-$offerId-${idx + 1}",
                        name = skuName,
                        type = "SINGLE",
                        specs = specs,
                        costPriceCny = fallbackPrice,
                        salePrice = fallbackPrice,
                        sourceStock = null,
                        selected = true,
                        imageUrl = img,
                        sourceImageUrl = img,
                    ),
                )
            }

            // 补充仅存在于 variants[] 而未出现在 variantOptions[] 的条目，避免丢失
            if (variants.isArray) {
                val primaryAxis = nonEmptyAxes.first().name
                var extraIdx = drafts.size
                for (variant in variants) {
                    val vName = variant.textOrNull("name") ?: continue
                    if (vName in matchedVariantNames) continue
                    val alreadyPresent = drafts.any { it.name == vName }
                    if (alreadyPresent) continue
                    extraIdx++
                    val img = variant.textOrNull("imageUrl")
                    drafts.add(
                        SourcingSkuDraftDto(
                            sourceSkuId = "var-$extraIdx",
                            skuCode = "SKU-1688-$offerId-$extraIdx",
                            name = vName,
                            type = "SINGLE",
                            specs = mapOf(primaryAxis to vName),
                            costPriceCny = fallbackPrice,
                            salePrice = fallbackPrice,
                            sourceStock = null,
                            selected = true,
                            imageUrl = img,
                            sourceImageUrl = img,
                        ),
                    )
                }
            }
            return drafts
        }

        if (variants.isArray && variants.size() > 0) {
            val axisName = variantOptions.firstOrNull()?.name ?: "规格"
            return variants.mapIndexed { idx, variant ->
                val vName = variant.textOrNull("name") ?: "规格 ${idx + 1}"
                val img = variant.textOrNull("imageUrl")
                SourcingSkuDraftDto(
                    sourceSkuId = "var-${idx + 1}",
                    skuCode = "SKU-1688-$offerId-${idx + 1}",
                    name = vName,
                    type = "SINGLE",
                    specs = mapOf(axisName to vName),
                    costPriceCny = fallbackPrice,
                    salePrice = fallbackPrice,
                    sourceStock = null,
                    selected = true,
                    imageUrl = img,
                    sourceImageUrl = img,
                )
            }
        }

        return listOf(
            SourcingSkuDraftDto(
                sourceSkuId = "default",
                skuCode = "SKU-1688-$offerId-1",
                name = node.textOrNull("title")?.take(128) ?: "默认规格",
                type = "SINGLE",
                specs = mapOf("Default" to "Default"),
                costPriceCny = fallbackPrice,
                salePrice = fallbackPrice,
                sourceStock = node.intOrNull("stockAvailable"),
                selected = node.boolOrNull("soldOut") != true,
            ),
        )
    }

    private fun expandOptionCombinations(
        axes: List<VariantOptionDto>,
        maxCombinations: Int,
    ): List<Map<String, String>> {
        var acc = listOf<Map<String, String>>(linkedMapOf())
        for (axis in axes) {
            val next = mutableListOf<Map<String, String>>()
            outer@ for (prefix in acc) {
                for (value in axis.values) {
                    val copy = LinkedHashMap(prefix)
                    copy[axis.name] = value
                    next.add(copy)
                    if (next.size >= maxCombinations) break@outer
                }
            }
            acc = next
        }
        return acc
    }

    private const val MAX_VARIANT_COMBINATIONS = 200

    /**
     * 防御性解析 `skuDetails[].options`：
     * - 对象形式：`{"颜色": "黑色", "尺码": "L"}`
     * - 数组形式：`[{"name": "颜色", "value": "黑色"}]` / `[{"axis": "颜色", "value": "黑色"}]`
     */
    internal fun parseSkuOptions(optionsNode: JsonNode): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        when {
            optionsNode.isObject -> {
                optionsNode.fields().forEach { (k, v) ->
                    val key = k.trim()
                    val value = v.asText("").trim()
                    if (key.isNotEmpty() && value.isNotEmpty()) {
                        result[key] = value
                    }
                }
            }
            optionsNode.isArray -> {
                for (el in optionsNode) {
                    val key = el.textOrNull("name")
                        ?: el.textOrNull("axis")
                        ?: el.textOrNull("key")
                        ?: continue
                    val value = el.textOrNull("value") ?: continue
                    result[key] = value
                }
            }
        }
        return result
    }

    private fun buildSpecMappings(
        variantOptions: List<VariantOptionDto>,
        skuDrafts: List<SourcingSkuDraftDto>,
    ): List<SpecMappingDto> {
        val translatedByAxis = variantOptions.associateBy({ it.name }, { it.nameTranslated })
        val axisNames = LinkedHashSet<String>()
        variantOptions.forEach { if (it.name.isNotBlank()) axisNames.add(it.name) }
        skuDrafts.forEach { sku -> sku.specs.keys.forEach { if (it.isNotBlank()) axisNames.add(it) } }
        return axisNames.map { axis ->
            SpecMappingDto(
                sourceAxisName = axis,
                sourceAxisNameTranslated = translatedByAxis[axis],
                mode = SpecMappingMode.AUTO_CREATE,
                targetAttributeCode = null,
                newAttributeName = axis,
            )
        }
    }

    private fun JsonNode.textOrNull(field: String): String? {
        val node = path(field)
        if (node.isMissingNode || node.isNull) return null
        val text = node.asText("").trim()
        return text.takeIf { it.isNotEmpty() }
    }

    private fun JsonNode.decimalOrNull(field: String): BigDecimal? {
        val node = path(field)
        if (node.isMissingNode || node.isNull) return null
        return when {
            node.isNumber -> node.decimalValue()
            node.isTextual -> node.asText().trim().toBigDecimalOrNull()
            else -> null
        }
    }

    private fun JsonNode.intOrNull(field: String): Int? {
        val node = path(field)
        if (node.isMissingNode || node.isNull) return null
        return when {
            node.isNumber -> node.intValue()
            node.isTextual -> node.asText().trim().toIntOrNull()
            else -> null
        }
    }

    private fun JsonNode.boolOrNull(field: String): Boolean? {
        val node = path(field)
        if (node.isMissingNode || node.isNull) return null
        return when {
            node.isBoolean -> node.booleanValue()
            else -> null
        }
    }
}
