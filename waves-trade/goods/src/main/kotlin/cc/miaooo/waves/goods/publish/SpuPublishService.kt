package cc.miaooo.waves.goods.publish

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.PublishAction
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SpuPublishStatus
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.GoodsPublishCompleted
import cc.miaooo.waves.common.event.GoodsPublishRequested
import cc.miaooo.waves.common.event.GoodsPublishRequestedPayload
import cc.miaooo.waves.common.event.PublishChannelConfigPayload
import cc.miaooo.waves.common.event.PublishOptionPayload
import cc.miaooo.waves.common.event.PublishPricePayload
import cc.miaooo.waves.common.event.PublishStepLog
import cc.miaooo.waves.common.event.PublishVariantPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.entity.Sku
import cc.miaooo.waves.goods.publish.dto.PrecheckChannelSnapshot
import cc.miaooo.waves.goods.publish.dto.PublishChannelConfigDto
import cc.miaooo.waves.goods.publish.dto.PublishIssueScope
import cc.miaooo.waves.goods.publish.dto.PublishIssueSeverity
import cc.miaooo.waves.goods.publish.dto.PublishOptionDto
import cc.miaooo.waves.goods.publish.dto.PublishPrecheckResponse
import cc.miaooo.waves.goods.publish.dto.PublishPriceDto
import cc.miaooo.waves.goods.publish.dto.PublishValidationIssue
import cc.miaooo.waves.goods.publish.dto.PublishVariantDto
import cc.miaooo.waves.goods.publish.dto.SaveSpuListingRequest
import cc.miaooo.waves.goods.publish.dto.SpuChannelListingResponse
import cc.miaooo.waves.goods.publish.dto.SpuPublishLogResponse
import cc.miaooo.waves.goods.publish.entity.SpuChannelListing
import cc.miaooo.waves.goods.publish.entity.SpuPublishLog
import cc.miaooo.waves.goods.publish.repository.SpuChannelListingRepository
import cc.miaooo.waves.goods.publish.repository.SpuPublishLogRepository
import cc.miaooo.waves.goods.repository.GoodsRepository
import cc.miaooo.waves.goods.repository.SkuRepository
import cc.miaooo.waves.goods.repository.SpuRepository
import cc.miaooo.waves.goods.service.GoodsService
import cc.miaooo.waves.goods.service.NoOpGoodsEventPublisher
import cc.miaooo.waves.goods.util.AssetUrlResolver
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.LocalDateTime
import java.util.UUID

/**
 * SPU 维度多渠道商品刊登领域服务（存量 `spu` / `sku` / `goods` 表零改动）：
 * - 草稿/编辑/失败态全部收口在 `spu_channel_listing` 与 `spu_publish_log`；
 * - 发布前执行表单基础校验 + 5 条渠道集成阻断校验 + 1 条缺货提醒；
 * - 发布成功回调后复用既有 [GoodsService] 幂等 Upsert `goods` 并触发 `GoodsListingChanged`。
 */
@Service
@Transactional
class SpuPublishService(
    private val listingRepository: SpuChannelListingRepository,
    private val logRepository: SpuPublishLogRepository,
    private val spuRepository: SpuRepository,
    private val skuRepository: SkuRepository,
    private val goodsRepository: GoodsRepository,
    private val goodsService: GoodsService,
    private val eventPublisher: EventPublisher = NoOpGoodsEventPublisher,
    private val objectMapper: ObjectMapper = jacksonObjectMapper(),
    private val clock: Clock = Clock.systemDefaultZone(),
) {

    @Autowired
    constructor(
        listingRepository: SpuChannelListingRepository,
        logRepository: SpuPublishLogRepository,
        spuRepository: SpuRepository,
        skuRepository: SkuRepository,
        goodsRepository: GoodsRepository,
        goodsService: GoodsService,
        eventPublisher: EventPublisher,
    ) : this(
        listingRepository = listingRepository,
        logRepository = logRepository,
        spuRepository = spuRepository,
        skuRepository = skuRepository,
        goodsRepository = goodsRepository,
        goodsService = goodsService,
        eventPublisher = eventPublisher,
        objectMapper = jacksonObjectMapper(),
        clock = Clock.systemDefaultZone(),
    )

    private val log = LoggerFactory.getLogger(javaClass)

    fun prepare(
        spuCode: String,
        shopCode: String,
        salesPlatform: SalesPlatform? = null,
        requestOrigin: String? = null,
    ): SpuChannelListingResponse {
        val normSpu = spuCode.trim()
        val normShop = shopCode.trim().uppercase()
        val existing = listingRepository.findBySpuCodeAndShopCode(normSpu, normShop)
        if (existing != null) {
            return toResponse(existing, requestOrigin)
        }

        val spu = spuRepository.findBySpuCode(normSpu)
            ?: throw BusinessException(BusinessException.SPU_NOT_FOUND, "SPU 不存在: $normSpu")
        val skus = skuRepository.listBySpuCode(normSpu)
        val imageUrls = parseImagesString(spu.images)
            .map { AssetUrlResolver.resolveToAbsoluteUrl(it, requestOrigin) }
        val (options, variants) = deriveOptionsAndVariants(skus)
        val handle = buildDefaultHandle(normShop, normSpu)

        val listing = SpuChannelListing().apply {
            this.spuCode = normSpu
            this.shopCode = normShop
            this.salesPlatform = salesPlatform ?: SalesPlatform.INDEPENDENT
            this.publishStatus = SpuPublishStatus.DRAFT
            this.targetStatus = "published"
            this.title = spu.name.ifBlank { normSpu }
            this.subtitle = spu.brand.trim().takeIf { it.isNotEmpty() }
            this.handle = handle
            this.description = spu.description
            this.thumbnailUrl = imageUrls.firstOrNull()
            this.imagesJson = objectMapper.writeValueAsString(imageUrls)
            this.optionsJson = objectMapper.writeValueAsString(options)
            this.channelConfigJson = objectMapper.writeValueAsString(PublishChannelConfigDto())
            this.variantsJson = objectMapper.writeValueAsString(variants)
        }
        return toResponse(listingRepository.save(listing), requestOrigin)
    }

    fun saveDraft(
        id: Long,
        request: SaveSpuListingRequest,
        requestOrigin: String? = null,
    ): SpuChannelListingResponse {
        val listing = requireListing(id)
        if (listing.publishStatus == SpuPublishStatus.PUBLISHING) {
            throw BusinessException(
                BusinessException.SPU_LISTING_STATUS_INVALID,
                "刊登单正在发布中，暂不可编辑: $id",
            )
        }
        val existingVariantsBySku = readVariants(listing.variantsJson).associateBy { it.skuCode }
        val normalizedOptions = LinkedHashMap<String, Pair<String, LinkedHashSet<String>>>()
        for (opt in request.options) {
            val title = opt.title.trim()
            if (title.isEmpty()) continue
            val lower = title.lowercase()
            if (lower in normalizedOptions) continue
            val values = LinkedHashSet<String>()
            for (v in opt.values) {
                val trimmedVal = v.trim()
                if (trimmedVal.isNotEmpty()) values.add(trimmedVal)
            }
            normalizedOptions[lower] = title to values
        }
        val canonicalOptions = normalizedOptions.values.toList()

        val mergedVariants = request.variants.map { incoming ->
            val normSkuCode = incoming.skuCode.trim()
            val keptVariantId = incoming.externalVariantId?.trim()?.takeIf { it.isNotEmpty() }
                ?: existingVariantsBySku[normSkuCode]?.externalVariantId
            val alignedOptions = LinkedHashMap<String, String>()
            for ((canonicalTitle, optValues) in canonicalOptions) {
                val rawValue = incoming.options[canonicalTitle]
                    ?: incoming.options.entries
                        .firstOrNull { it.key.trim().equals(canonicalTitle, ignoreCase = true) }
                        ?.value
                val trimmedValue = rawValue?.trim().orEmpty()
                if (trimmedValue.isNotEmpty()) {
                    alignedOptions[canonicalTitle] = trimmedValue
                    optValues.add(trimmedValue)
                }
            }
            val derivedTitle = if (alignedOptions.isNotEmpty() && alignedOptions != mapOf("Default" to "Default")) {
                alignedOptions.values.joinToString(" / ")
            } else {
                normSkuCode
            }
            incoming.copy(
                skuCode = normSkuCode,
                platformSku = incoming.platformSku.trim(),
                variantTitle = incoming.variantTitle.trim().ifEmpty { derivedTitle },
                options = alignedOptions,
                externalVariantId = keptVariantId,
                prices = incoming.prices.map { p ->
                    p.copy(currencyCode = p.currencyCode.trim().lowercase())
                },
            )
        }
        val finalOptions = canonicalOptions.map { (title, values) ->
            PublishOptionDto(title = title, values = values.toList())
        }
        val cleanedImages = request.imageUrls
            .map { AssetUrlResolver.resolveToAbsoluteUrl(it, requestOrigin) }
            .filter { it.isNotEmpty() }
        val resolvedThumb = request.thumbnailUrl
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { AssetUrlResolver.resolveToAbsoluteUrl(it, requestOrigin) }
            ?: cleanedImages.firstOrNull()

        listing.title = request.title.trim()
        listing.subtitle = request.subtitle?.trim()?.takeIf { it.isNotEmpty() }
        listing.handle = request.handle.trim()
        listing.description = request.description
        listing.targetStatus = request.targetStatus.trim().lowercase().ifBlank { "published" }
        listing.thumbnailUrl = resolvedThumb
        listing.imagesJson = objectMapper.writeValueAsString(cleanedImages)
        listing.optionsJson = objectMapper.writeValueAsString(finalOptions)
        listing.channelConfigJson = objectMapper.writeValueAsString(request.channelConfig)
        listing.variantsJson = objectMapper.writeValueAsString(mergedVariants)
        return toResponse(listingRepository.save(listing), requestOrigin)
    }

    fun syncSkus(id: Long): SpuChannelListingResponse {
        val listing = requireListing(id)
        if (listing.publishStatus == SpuPublishStatus.PUBLISHING) {
            throw BusinessException(
                BusinessException.SPU_LISTING_STATUS_INVALID,
                "刊登单正在发布中，暂不可同步 SKU: $id",
            )
        }
        spuRepository.findBySpuCode(listing.spuCode)
            ?: throw BusinessException(BusinessException.SPU_NOT_FOUND, "SPU 不存在: ${listing.spuCode}")

        val skus = skuRepository.listBySpuCode(listing.spuCode)
        val (derivedOptions, derivedVariants) = deriveOptionsAndVariants(skus)
        val existingVariants = readVariants(listing.variantsJson)
        val existingBySku = existingVariants.associateBy { it.skuCode }
        val derivedSkuCodes = derivedVariants.map { it.skuCode }.toSet()

        val mergedVariants = derivedVariants.map { derived ->
            val prev = existingBySku[derived.skuCode]
            if (prev != null) {
                prev.copy(
                    platformSku = prev.platformSku.trim().ifBlank { derived.platformSku },
                    variantTitle = derived.variantTitle,
                    options = derived.options,
                )
            } else {
                derived
            }
        } + existingVariants
            .filter { it.skuCode !in derivedSkuCodes && !it.externalVariantId.isNullOrBlank() }
            .map { it.copy(selected = false) }

        listing.optionsJson = objectMapper.writeValueAsString(derivedOptions)
        listing.variantsJson = objectMapper.writeValueAsString(mergedVariants)
        return toResponse(listingRepository.save(listing))
    }

    @Transactional(readOnly = true)
    fun precheck(
        id: Long,
        snapshot: PrecheckChannelSnapshot? = null,
        requestOrigin: String? = null,
    ): PublishPrecheckResponse {
        val listing = requireListing(id)
        val snap = snapshot ?: PrecheckChannelSnapshot()
        val issues = mutableListOf<PublishValidationIssue>()

        val spu = spuRepository.findBySpuCode(listing.spuCode)
        val imageUrls = readImages(listing.imagesJson)
            .map { AssetUrlResolver.resolveToAbsoluteUrl(it, requestOrigin) }
        val options = readOptions(listing.optionsJson)
        val channelConfig = readChannelConfig(listing.channelConfigJson)
        val allVariants = readVariants(listing.variantsJson)
        val selectedVariants = allVariants.filter { it.selected }

        // A. 常规表单基础校验
        if (spu == null || spu.status != 1) {
            issues.add(
                PublishValidationIssue(
                    code = "SPU_DISABLED",
                    severity = PublishIssueSeverity.ERROR,
                    scope = PublishIssueScope.SPU,
                    fieldPath = "spuCode",
                    targetCode = listing.spuCode,
                    title = "SPU 已停用或不存在",
                    message = "请先启用 SPU 后再发布",
                ),
            )
        }
        if (listing.title.isBlank() || listing.title.length > 200) {
            issues.add(
                PublishValidationIssue(
                    code = "TITLE_REQUIRED",
                    severity = PublishIssueSeverity.ERROR,
                    scope = PublishIssueScope.SPU,
                    fieldPath = "title",
                    title = "未填写标题",
                    message = "标题不能为空且不超过 200 字",
                ),
            )
        }
        if (!HANDLE_REGEX.matches(listing.handle.trim())) {
            issues.add(
                PublishValidationIssue(
                    code = "HANDLE_INVALID",
                    severity = PublishIssueSeverity.ERROR,
                    scope = PublishIssueScope.SPU,
                    fieldPath = "handle",
                    title = "链接标识格式无效",
                    message = "仅支持小写字母、数字和 -",
                ),
            )
        }
        imageUrls.forEachIndexed { idx, url ->
            if (!HTTP_URL_REGEX.matches(url.trim())) {
                issues.add(
                    PublishValidationIssue(
                        code = "IMAGE_URL_INVALID",
                        severity = PublishIssueSeverity.ERROR,
                        scope = PublishIssueScope.IMAGES,
                        fieldPath = "imageUrls[$idx]",
                        title = "第 ${idx + 1} 张图片地址无效",
                        message = "需为 http(s):// 链接",
                    ),
                )
            }
        }
        if (selectedVariants.isEmpty()) {
            issues.add(
                PublishValidationIssue(
                    code = "VARIANTS_EMPTY",
                    severity = PublishIssueSeverity.ERROR,
                    scope = PublishIssueScope.VARIANT,
                    fieldPath = "variants",
                    title = "未勾选 SKU",
                    message = "至少选择 1 个变体",
                ),
            )
        }

        // B. 5 条渠道集成阻断校验 + 1 条缺货提醒
        if (!snap.adapterEnabled || !snap.reachable) {
            issues.add(
                PublishValidationIssue(
                    code = "CHANNEL_READY",
                    severity = PublishIssueSeverity.ERROR,
                    scope = PublishIssueScope.CHANNEL_CONFIG,
                    fieldPath = "shopCode",
                    targetCode = listing.shopCode,
                    title = if (!snap.adapterEnabled) "店铺未启用刊登" else "无法连接目标店铺",
                    message = if (!snap.adapterEnabled) "请先启用店铺刊登适配器" else "请检查目标店铺网络与密钥配置",
                ),
            )
        }
        val enabledChannels = snap.enabledSalesChannelIds.toSet()
        val hasValidChannel = channelConfig.salesChannelIds.isNotEmpty() &&
            (enabledChannels.isEmpty() || channelConfig.salesChannelIds.all { it in enabledChannels })
        if (!hasValidChannel) {
            issues.add(
                PublishValidationIssue(
                    code = "SALES_CHANNEL_REQUIRED",
                    severity = PublishIssueSeverity.ERROR,
                    scope = PublishIssueScope.CHANNEL_CONFIG,
                    fieldPath = "channelConfig.salesChannelIds",
                    targetCode = listing.shopCode,
                    title = "未选择有效销售渠道",
                    message = "前台将无法展示此商品",
                ),
            )
        }
        val shippingProfile = channelConfig.shippingProfileId?.trim().orEmpty()
        val validProfiles = snap.validShippingProfileIds.toSet()
        if (shippingProfile.isEmpty() || (validProfiles.isNotEmpty() && shippingProfile !in validProfiles)) {
            issues.add(
                PublishValidationIssue(
                    code = "SHIPPING_PROFILE_REQUIRED",
                    severity = PublishIssueSeverity.ERROR,
                    scope = PublishIssueScope.CHANNEL_CONFIG,
                    fieldPath = "channelConfig.shippingProfileId",
                    targetCode = listing.shopCode,
                    title = "未选择运费方案",
                    message = "买家结账无法匹配物流",
                ),
            )
        }

        val regionCurrencies = snap.regionCurrencyCodes
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
            .ifEmpty { setOf("eur", "usd") }

        val skusByCode = skuRepository.findBySkuCodeIn(selectedVariants.map { it.skuCode }).associateBy { it.skuCode }
        val ownPlatformSkus = mutableSetOf<String>()
        val optionCombos = mutableMapOf<String, String>()
        val rawOptTitles = options.map { it.title.trim() }.filter { it.isNotEmpty() }
        val seenOptTitles = mutableSetOf<String>()
        for (title in rawOptTitles) {
            if (!seenOptTitles.add(title.lowercase())) {
                issues.add(
                    PublishValidationIssue(
                        code = "OPTION_TITLE_DUPLICATE",
                        severity = PublishIssueSeverity.ERROR,
                        scope = PublishIssueScope.VARIANT,
                        fieldPath = "options",
                        title = "属性名重复: $title",
                        message = "同一商品内属性名不可重复",
                    ),
                )
            }
        }
        val requiredOptTitles = rawOptTitles.distinctBy { it.lowercase() }
        if (selectedVariants.size > 1 && requiredOptTitles.isEmpty()) {
            issues.add(
                PublishValidationIssue(
                    code = "OPTIONS_REQUIRED_FOR_MULTI_VARIANT",
                    severity = PublishIssueSeverity.ERROR,
                    scope = PublishIssueScope.VARIANT,
                    fieldPath = "options",
                    title = "多变体商品需配置属性维度",
                    message = "勾选多个 SKU 时请至少添加一个属性名以区分规格",
                ),
            )
        }

        selectedVariants.forEachIndexed { idx, variant ->
            val pSku = variant.platformSku.trim()
            val skuEntity = skusByCode[variant.skuCode]
            if (skuEntity == null || skuEntity.status != 1) {
                issues.add(
                    PublishValidationIssue(
                        code = "SKU_DISABLED",
                        severity = PublishIssueSeverity.ERROR,
                        scope = PublishIssueScope.VARIANT,
                        fieldPath = "variants[$idx].skuCode",
                        targetCode = variant.skuCode,
                        title = "${variant.skuCode} 已停用或不存在",
                        message = "请取消勾选或先启用该 SKU",
                    ),
                )
            }
            if (pSku.isEmpty()) {
                issues.add(
                    PublishValidationIssue(
                        code = "PLATFORM_SKU_CONFLICT",
                        severity = PublishIssueSeverity.ERROR,
                        scope = PublishIssueScope.VARIANT,
                        fieldPath = "variants[$idx].platformSku",
                        targetCode = variant.skuCode,
                        title = "${variant.skuCode} 缺少 SKU",
                        message = "请填写平台 SKU",
                    ),
                )
            } else if (!ownPlatformSkus.add(pSku.uppercase())) {
                issues.add(
                    PublishValidationIssue(
                        code = "PLATFORM_SKU_CONFLICT",
                        severity = PublishIssueSeverity.ERROR,
                        scope = PublishIssueScope.VARIANT,
                        fieldPath = "variants[$idx].platformSku",
                        targetCode = variant.skuCode,
                        title = "SKU \"$pSku\" 重复",
                        message = "同商品内变体 SKU 必须唯一",
                    ),
                )
            } else {
                val occupied = goodsRepository.findByShopCodeAndPlatformSku(listing.shopCode, pSku)
                if (occupied != null && !occupied.relatedSkuCode.isNullOrBlank() && occupied.relatedSkuCode != variant.skuCode) {
                    issues.add(
                        PublishValidationIssue(
                            code = "PLATFORM_SKU_CONFLICT",
                            severity = PublishIssueSeverity.ERROR,
                            scope = PublishIssueScope.VARIANT,
                            fieldPath = "variants[$idx].platformSku",
                            targetCode = variant.skuCode,
                            title = "SKU \"$pSku\" 已被占用",
                            message = "同店铺下已绑定其他内部 SKU (${occupied.relatedSkuCode})",
                        ),
                    )
                }
            }

            if (requiredOptTitles.isNotEmpty()) {
                val resolvedOptValues = requiredOptTitles.associateWith { title ->
                    (variant.options[title]
                        ?: variant.options.entries.firstOrNull { it.key.trim().equals(title, ignoreCase = true) }?.value)
                        ?.trim()
                        .orEmpty()
                }
                val missingOpt = requiredOptTitles.firstOrNull { resolvedOptValues[it].isNullOrBlank() }
                if (missingOpt != null) {
                    issues.add(
                        PublishValidationIssue(
                            code = "OPTION_VALUE_MISSING",
                            severity = PublishIssueSeverity.ERROR,
                            scope = PublishIssueScope.VARIANT,
                            fieldPath = "variants[$idx].options",
                            targetCode = variant.skuCode,
                            title = "${variant.skuCode} 规格不完整",
                            message = "缺少属性: $missingOpt",
                        ),
                    )
                } else {
                    val comboKey = requiredOptTitles.joinToString("|") { "${it.lowercase()}=${resolvedOptValues[it]!!.lowercase()}" }
                    val prevSku = optionCombos.putIfAbsent(comboKey, variant.skuCode)
                    if (prevSku != null) {
                        issues.add(
                            PublishValidationIssue(
                                code = "OPTION_COMBINATION_DUPLICATE",
                                severity = PublishIssueSeverity.ERROR,
                                scope = PublishIssueScope.VARIANT,
                                fieldPath = "variants[$idx].options",
                                targetCode = variant.skuCode,
                                title = "${variant.skuCode} 规格组合重复",
                                message = "与 $prevSku 规格组合相同",
                            ),
                        )
                    }
                }
            }

            val hasNegativePrice = variant.prices.any { it.amount < BigDecimal.ZERO }
            val hasRegionPrice = variant.prices.any {
                it.amount >= BigDecimal.ZERO && it.currencyCode.trim().lowercase() in regionCurrencies
            }
            if (hasNegativePrice || !hasRegionPrice) {
                val currencyDisplay = regionCurrencies.joinToString(" / ") { it.uppercase() }
                issues.add(
                    PublishValidationIssue(
                        code = "PRICE_CURRENCY_REQUIRED",
                        severity = PublishIssueSeverity.ERROR,
                        scope = PublishIssueScope.VARIANT,
                        fieldPath = "variants[$idx].prices",
                        targetCode = variant.skuCode,
                        title = if (hasNegativePrice) "${variant.skuCode} 售价无效" else "${variant.skuCode} 缺少售价",
                        message = if (hasNegativePrice) "售价需大于或等于 0" else "$currencyDisplay 至少填一个",
                    ),
                )
            }

            val stockQty = snap.sellableStockBySku[variant.skuCode]
            if (stockQty != null && stockQty <= 0) {
                issues.add(
                    PublishValidationIssue(
                        code = "SELLABLE_STOCK_ZERO",
                        severity = PublishIssueSeverity.WARNING,
                        scope = PublishIssueScope.VARIANT,
                        fieldPath = "variants[$idx].skuCode",
                        targetCode = variant.skuCode,
                        title = "${variant.skuCode} 当前缺货",
                        message = "可继续发布，前台将显示缺货",
                    ),
                )
            }
        }

        val blockingCount = issues.count { it.severity == PublishIssueSeverity.ERROR }
        val warningCount = issues.count { it.severity == PublishIssueSeverity.WARNING }
        return PublishPrecheckResponse(
            publishable = blockingCount == 0,
            blockingCount = blockingCount,
            warningCount = warningCount,
            channelReachable = snap.reachable,
            issues = issues,
        )
    }

    fun publish(
        id: Long,
        snapshot: PrecheckChannelSnapshot? = null,
        operatorName: String? = null,
        requestOrigin: String? = null,
    ): SpuChannelListingResponse {
        val listing = requireListing(id)
        if (listing.publishStatus == SpuPublishStatus.PUBLISHING) {
            throw BusinessException(
                BusinessException.SPU_LISTING_STATUS_INVALID,
                "刊登单正在发布中，请勿重复提交: $id",
            )
        }
        val check = precheck(id, snapshot, requestOrigin)
        if (!check.publishable) {
            val summary = check.issues.filter { it.severity == PublishIssueSeverity.ERROR }
                .joinToString("；") { it.title }
            throw BusinessException(
                BusinessException.SPU_LISTING_PRECHECK_FAILED,
                "发布前校验未通过: $summary",
            )
        }

        val requestId = "PUB-${listing.shopCode}-${listing.spuCode}-${UUID.randomUUID().toString().take(8)}"
        val options = readOptions(listing.optionsJson)
        val channelConfig = readChannelConfig(listing.channelConfigJson)
        val selectedVariants = readVariants(listing.variantsJson).filter { it.selected }
        val imageUrls = readImages(listing.imagesJson)
            .map { AssetUrlResolver.resolveToAbsoluteUrl(it, requestOrigin) }
        val resolvedThumb = listing.thumbnailUrl
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { AssetUrlResolver.resolveToAbsoluteUrl(it, requestOrigin) }
            ?: imageUrls.firstOrNull()

        listing.imagesJson = objectMapper.writeValueAsString(imageUrls)
        listing.thumbnailUrl = resolvedThumb

        val payload = GoodsPublishRequestedPayload(
            publishRequestId = requestId,
            listingId = listing.id!!,
            spuCode = listing.spuCode,
            shopCode = listing.shopCode,
            salesPlatform = listing.salesPlatform,
            action = PublishAction.CREATE_OR_UPDATE,
            targetStatus = listing.targetStatus,
            existingExternalProductId = listing.externalProductId,
            title = listing.title,
            subtitle = listing.subtitle,
            handle = listing.handle,
            description = listing.description,
            thumbnailUrl = resolvedThumb,
            imageUrls = imageUrls,
            options = options.map { PublishOptionPayload(it.title, it.values) },
            channelConfig = PublishChannelConfigPayload(
                salesChannelIds = channelConfig.salesChannelIds,
                shippingProfileId = channelConfig.shippingProfileId,
                categoryIds = channelConfig.categoryIds,
                discountable = channelConfig.discountable,
                weight = channelConfig.weight,
                length = channelConfig.length,
                width = channelConfig.width,
                height = channelConfig.height,
                originCountry = channelConfig.originCountry,
                hsCode = channelConfig.hsCode,
                material = channelConfig.material,
            ),
            variants = selectedVariants.map {
                PublishVariantPayload(
                    skuCode = it.skuCode,
                    platformSku = it.platformSku,
                    variantTitle = it.variantTitle,
                    options = it.options,
                    prices = it.prices.map { p -> PublishPricePayload(p.currencyCode.lowercase(), p.amount) },
                    allowBackorder = it.allowBackorder,
                    barcode = it.barcode,
                    existingExternalVariantId = it.externalVariantId,
                )
            },
        )

        val now = LocalDateTime.now(clock)
        listing.publishStatus = SpuPublishStatus.PUBLISHING
        listing.lastPublishRequestId = requestId
        listing.lastErrorCode = null
        listing.lastErrorMessage = null
        listingRepository.save(listing)

        logRepository.save(
            SpuPublishLog().apply {
                this.listingId = listing.id!!
                this.publishRequestId = requestId
                this.action = PublishAction.CREATE_OR_UPDATE
                this.status = "PUBLISHING"
                this.requestSnapshotJson = objectMapper.writeValueAsString(payload)
                this.operatorName = operatorName
                this.startedAt = now
            },
        )
        publishEvent(GoodsPublishRequested(aggregateId = "${listing.shopCode}:${listing.spuCode}", payload = payload))
        return toResponse(listing, requestOrigin)
    }

    fun unpublish(id: Long, operatorName: String? = null): SpuChannelListingResponse {
        val listing = requireListing(id)
        if (listing.publishStatus == SpuPublishStatus.PUBLISHING) {
            throw BusinessException(
                BusinessException.SPU_LISTING_STATUS_INVALID,
                "刊登单正在发布中，请稍后再下架: $id",
            )
        }
        val externalProductId = listing.externalProductId?.trim().orEmpty()
        if (externalProductId.isEmpty()) {
            throw BusinessException(
                BusinessException.SPU_LISTING_STATUS_INVALID,
                "该 SPU 尚未发布至外部平台，无需下架: $id",
            )
        }
        val requestId = "UNPUB-${listing.shopCode}-${listing.spuCode}-${UUID.randomUUID().toString().take(8)}"
        val payload = GoodsPublishRequestedPayload(
            publishRequestId = requestId,
            listingId = listing.id!!,
            spuCode = listing.spuCode,
            shopCode = listing.shopCode,
            salesPlatform = listing.salesPlatform,
            action = PublishAction.UNPUBLISH,
            targetStatus = "draft",
            existingExternalProductId = externalProductId,
            title = listing.title,
            subtitle = listing.subtitle,
            handle = listing.handle,
            description = listing.description,
        )
        val now = LocalDateTime.now(clock)
        listing.publishStatus = SpuPublishStatus.PUBLISHING
        listing.lastPublishRequestId = requestId
        listing.lastErrorCode = null
        listing.lastErrorMessage = null
        listingRepository.save(listing)

        logRepository.save(
            SpuPublishLog().apply {
                this.listingId = listing.id!!
                this.publishRequestId = requestId
                this.action = PublishAction.UNPUBLISH
                this.status = "PUBLISHING"
                this.requestSnapshotJson = objectMapper.writeValueAsString(payload)
                this.operatorName = operatorName
                this.startedAt = now
            },
        )
        publishEvent(GoodsPublishRequested(aggregateId = "${listing.shopCode}:${listing.spuCode}", payload = payload))
        return toResponse(listing)
    }

    fun handlePublishCompleted(event: GoodsPublishCompleted) {
        val p = event.payload
        val listing = listingRepository.findById(p.listingId)
            ?: listingRepository.findBySpuCodeAndShopCode(p.spuCode, p.shopCode)
            ?: run {
                log.warn("忽略找不到刊登单的 GoodsPublishCompleted: listingId={}, spu={}, shop={}", p.listingId, p.spuCode, p.shopCode)
                return
            }

        val logEntry = logRepository.findByPublishRequestId(p.publishRequestId)
            ?: SpuPublishLog().apply {
                this.listingId = listing.id!!
                this.publishRequestId = p.publishRequestId
                this.action = p.action
                this.startedAt = p.finishedAt
            }
        logEntry.status = if (p.success) "SUCCESS" else "FAILED"
        logEntry.errorCode = p.errorCode
        logEntry.errorSummary = p.errorSummary
        logEntry.stepLogsJson = objectMapper.writeValueAsString(p.stepLogs)
        logEntry.finishedAt = p.finishedAt
        logRepository.save(logEntry)

        if (!p.success) {
            listing.publishStatus = SpuPublishStatus.PUBLISH_FAILED
            listing.lastErrorCode = p.errorCode
            listing.lastErrorMessage = p.errorSummary
            listingRepository.save(listing)
            return
        }

        if (p.action == PublishAction.UNPUBLISH) {
            listing.publishStatus = SpuPublishStatus.UNPUBLISHED
            listing.lastErrorCode = null
            listing.lastErrorMessage = null
            listingRepository.save(listing)
            val platformSkus = readVariants(listing.variantsJson).filter { it.selected }.map { it.platformSku }
            goodsService.markOffSaleFromSpuUnpublish(listing.shopCode, platformSkus)
            return
        }

        val extProductId = p.externalProductId?.trim()?.takeIf { it.isNotEmpty() } ?: listing.externalProductId.orEmpty()
        listing.externalProductId = extProductId.ifEmpty { null }
        listing.publishStatus = SpuPublishStatus.PUBLISHED
        listing.lastErrorCode = null
        listing.lastErrorMessage = null
        listing.lastPublishedAt = p.finishedAt

        val variantIdBySku = p.variantResults.associateBy { it.skuCode }
        val updatedVariants = readVariants(listing.variantsJson).map { v ->
            val matched = variantIdBySku[v.skuCode]
            if (matched != null) v.copy(externalVariantId = matched.externalVariantId) else v
        }
        listing.variantsJson = objectMapper.writeValueAsString(updatedVariants)
        listingRepository.save(listing)

        val active = listing.targetStatus.equals("published", ignoreCase = true)
        updatedVariants.filter { it.selected }.forEach { v ->
            val displayName = listOfNotNull(
                listing.title.takeIf { it.isNotBlank() },
                v.variantTitle.takeIf { it.isNotBlank() && it != "Default" },
            ).joinToString(" - ")
            goodsService.upsertFromSpuPublish(
                shopCode = listing.shopCode,
                salesPlatform = listing.salesPlatform.name,
                platformSku = v.platformSku,
                relatedSkuCode = v.skuCode,
                externalProductId = extProductId,
                displayName = displayName,
                active = active,
            )
        }
    }

    @Transactional(readOnly = true)
    fun getById(id: Long, requestOrigin: String? = null): SpuChannelListingResponse =
        toResponse(requireListing(id), requestOrigin)

    @Transactional(readOnly = true)
    fun listListings(
        shopCode: String?,
        spuCode: String?,
        publishStatus: SpuPublishStatus?,
        pageable: Pageable,
    ): PageResponse<SpuChannelListingResponse> =
        listingRepository.search(shopCode, spuCode, publishStatus, pageable).toResponse(::toResponse)

    @Transactional(readOnly = true)
    fun listLogs(listingId: Long): List<SpuPublishLogResponse> {
        requireListing(listingId)
        return logRepository.listByListingId(listingId).map { entity ->
            SpuPublishLogResponse(
                id = entity.id,
                listingId = entity.listingId,
                publishRequestId = entity.publishRequestId,
                action = entity.action,
                status = entity.status,
                errorCode = entity.errorCode,
                errorSummary = entity.errorSummary,
                stepLogs = readStepLogs(entity.stepLogsJson),
                operatorName = entity.operatorName,
                startedAt = entity.startedAt,
                finishedAt = entity.finishedAt,
            )
        }
    }

    private fun requireListing(id: Long): SpuChannelListing =
        listingRepository.findById(id)
            ?: throw BusinessException(BusinessException.SPU_LISTING_NOT_FOUND, "SPU 刊登单不存在: $id")

    private fun publishEvent(event: GoodsPublishRequested) {
        if (eventPublisher.isTransactional) {
            eventPublisher.publish(event)
        } else {
            runCatching { eventPublisher.publish(event) }
                .onFailure { log.warn("发布 GoodsPublishRequested 失败: key={}, {}", event.aggregateId, it.message) }
        }
    }

    private fun deriveOptionsAndVariants(skus: List<Sku>): Pair<List<PublishOptionDto>, List<PublishVariantDto>> {
        val optionValues = LinkedHashMap<String, LinkedHashSet<String>>()
        skus.forEach { sku ->
            sku.attributes.forEach { attr ->
                val key = attr.name.trim().ifEmpty { attr.code.trim() }
                val value = attr.value.trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    optionValues.getOrPut(key) { LinkedHashSet() }.add(value)
                }
            }
        }
        val options = if (optionValues.isEmpty()) {
            listOf(PublishOptionDto("Default", listOf("Default")))
        } else {
            optionValues.map { (k, vals) -> PublishOptionDto(k, vals.toList()) }
        }
        val variants = skus.map { sku ->
            val optMap = LinkedHashMap<String, String>()
            if (optionValues.isEmpty()) {
                optMap["Default"] = "Default"
            } else {
                sku.attributes.forEach { attr ->
                    val key = attr.name.trim().ifEmpty { attr.code.trim() }
                    val value = attr.value.trim()
                    if (key.isNotEmpty() && value.isNotEmpty()) {
                        optMap[key] = value
                    }
                }
            }
            val title = if (optMap.values.isNotEmpty() && optMap != mapOf("Default" to "Default")) {
                optMap.values.joinToString(" / ")
            } else {
                sku.name.ifBlank { sku.skuCode }
            }
            PublishVariantDto(
                skuCode = sku.skuCode,
                platformSku = sku.skuCode,
                variantTitle = title,
                selected = sku.status == 1,
                options = optMap,
                prices = listOf(PublishPriceDto("usd", sku.price)),
            )
        }
        return options to variants
    }

    private fun buildDefaultHandle(shopCode: String, spuCode: String): String =
        "waves-$shopCode-$spuCode"
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifEmpty { "product" }

    private fun parseImagesString(raw: String): List<String> =
        raw.split(',', '\n', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun readImages(json: String): List<String> =
        runCatching { objectMapper.readValue(json, object : TypeReference<List<String>>() {}) }.getOrDefault(emptyList())

    private fun readOptions(json: String): List<PublishOptionDto> =
        runCatching { objectMapper.readValue(json, object : TypeReference<List<PublishOptionDto>>() {}) }.getOrDefault(emptyList())

    private fun readChannelConfig(json: String): PublishChannelConfigDto =
        runCatching { objectMapper.readValue(json, PublishChannelConfigDto::class.java) }.getOrDefault(PublishChannelConfigDto())

    private fun readVariants(json: String): List<PublishVariantDto> =
        runCatching { objectMapper.readValue(json, object : TypeReference<List<PublishVariantDto>>() {}) }.getOrDefault(emptyList())

    private fun readStepLogs(json: String): List<PublishStepLog> =
        runCatching { objectMapper.readValue(json, object : TypeReference<List<PublishStepLog>>() {}) }.getOrDefault(emptyList())

    private fun toResponse(entity: SpuChannelListing, requestOrigin: String? = null): SpuChannelListingResponse {
        val resolvedImages = readImages(entity.imagesJson)
            .map { AssetUrlResolver.resolveToAbsoluteUrl(it, requestOrigin) }
        val resolvedThumb = entity.thumbnailUrl
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { AssetUrlResolver.resolveToAbsoluteUrl(it, requestOrigin) }
            ?: resolvedImages.firstOrNull()
        return SpuChannelListingResponse(
            id = entity.id,
            spuCode = entity.spuCode,
            shopCode = entity.shopCode,
            salesPlatform = entity.salesPlatform,
            publishStatus = entity.publishStatus,
            targetStatus = entity.targetStatus,
            title = entity.title,
            subtitle = entity.subtitle,
            handle = entity.handle,
            description = entity.description,
            thumbnailUrl = resolvedThumb,
            imageUrls = resolvedImages,
            options = readOptions(entity.optionsJson),
            channelConfig = readChannelConfig(entity.channelConfigJson),
            variants = readVariants(entity.variantsJson),
            externalProductId = entity.externalProductId,
            lastPublishRequestId = entity.lastPublishRequestId,
            lastErrorCode = entity.lastErrorCode,
            lastErrorMessage = entity.lastErrorMessage,
            lastPublishedAt = entity.lastPublishedAt,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
        )
    }

    companion object {
        private val HANDLE_REGEX = Regex("^[a-z0-9]+(?:-[a-z0-9]+)*$")
        private val HTTP_URL_REGEX = Regex("^https?://.+", RegexOption.IGNORE_CASE)
    }
}
