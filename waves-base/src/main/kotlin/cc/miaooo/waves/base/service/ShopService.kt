package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.dto.CreateShopRequest
import cc.miaooo.waves.base.dto.ShopResponse
import cc.miaooo.waves.base.dto.UpdateShopRequest
import cc.miaooo.waves.base.entity.Shop
import cc.miaooo.waves.base.repository.ShopRepository
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.ShopSecretConfigChanged
import cc.miaooo.waves.common.event.ShopSecretConfigChangedPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.secret.ShopSecretConfig
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

private object NoOpShopEventPublisher : EventPublisher {
    override fun publish(event: DomainEvent<*, *>) = Unit
}

@Service
@Transactional
class ShopService(
    private val shopRepository: ShopRepository,
    private val dictService: DictService,
    private val objectMapper: ObjectMapper = jacksonObjectMapper(),
    private val eventPublisher: EventPublisher = NoOpShopEventPublisher,
) {

    @Autowired
    constructor(
        shopRepository: ShopRepository,
        dictService: DictService,
        objectMapper: ObjectMapper,
        eventPublisherProvider: ObjectProvider<EventPublisher>,
    ) : this(
        shopRepository = shopRepository,
        dictService = dictService,
        objectMapper = objectMapper,
        eventPublisher = eventPublisherProvider.getIfAvailable { NoOpShopEventPublisher },
    )

    constructor(
        shopRepository: ShopRepository,
        dictService: DictService,
        eventPublisher: EventPublisher,
    ) : this(
        shopRepository = shopRepository,
        dictService = dictService,
        objectMapper = jacksonObjectMapper(),
        eventPublisher = eventPublisher,
    )

    private val log = LoggerFactory.getLogger(javaClass)

    fun create(request: CreateShopRequest): ShopResponse {
        val code = request.shopCode.trim().uppercase()
        if (shopRepository.existsByShopCode(code)) {
            throw BusinessException(
                BusinessException.SHOP_CODE_DUPLICATE,
                "店铺编码已存在: $code",
            )
        }
        val normalizedCountry = normalizeAndValidateCountry(request.countryCode)
        val resolvedSecret = resolveAndValidateSecretConfig(
            salesPlatform = request.salesPlatform,
            incoming = request.secretConfig,
            existing = null,
            preserveIfNull = false,
        )
        val entity = Shop().apply {
            shopCode = code
            shopName = request.shopName.trim()
            salesPlatform = request.salesPlatform
            countryCode = normalizedCountry
            status = 1
            platformConfigJson = request.platformConfigJson?.trim()?.takeIf { it.isNotEmpty() }
            secretConfigJson = serializeSecretConfig(resolvedSecret)
        }
        val saved = shopRepository.save(entity)
        if (resolvedSecret.authorized || resolvedSecret.secret != null) {
            publishSecretConfigChanged(saved, resolvedSecret)
        }
        return toResponse(saved)
    }

    fun update(shopCode: String, request: UpdateShopRequest): ShopResponse {
        val code = shopCode.trim().uppercase()
        val entity = shopRepository.findByShopCode(code)
            ?: throw BusinessException(
                BusinessException.SHOP_NOT_FOUND,
                "店铺不存在: $code",
            )
        val normalizedCountry = normalizeAndValidateCountry(request.countryCode)
        val prevName = entity.shopName
        val prevPlatform = entity.salesPlatform
        val prevStatus = entity.status
        val existingSecret = parseSecretConfig(entity.secretConfigJson)
        val resolvedSecret = resolveAndValidateSecretConfig(
            salesPlatform = request.salesPlatform,
            incoming = request.secretConfig,
            existing = existingSecret,
            preserveIfNull = true,
        )
        entity.apply {
            shopName = request.shopName.trim()
            salesPlatform = request.salesPlatform
            countryCode = normalizedCountry
            status = request.status
            platformConfigJson = request.platformConfigJson?.trim()?.takeIf { it.isNotEmpty() }
            secretConfigJson = serializeSecretConfig(resolvedSecret)
        }
        val saved = shopRepository.save(entity)
        val secretChanged = resolvedSecret != existingSecret
        val hasSecret = existingSecret.authorized || existingSecret.secret != null ||
            resolvedSecret.authorized || resolvedSecret.secret != null
        val metadataChanged = saved.shopName != prevName ||
            saved.salesPlatform != prevPlatform ||
            saved.status != prevStatus
        if (secretChanged || (hasSecret && metadataChanged)) {
            publishSecretConfigChanged(saved, resolvedSecret)
        }
        return toResponse(saved)
    }

    fun updateSecretConfig(shopCode: String, request: ShopSecretConfig): ShopResponse {
        val code = shopCode.trim().uppercase()
        val entity = shopRepository.findByShopCode(code)
            ?: throw BusinessException(
                BusinessException.SHOP_NOT_FOUND,
                "店铺不存在: $code",
            )
        val existingSecret = parseSecretConfig(entity.secretConfigJson)
        val resolvedSecret = resolveAndValidateSecretConfig(
            salesPlatform = entity.salesPlatform,
            incoming = request,
            existing = existingSecret,
            preserveIfNull = false,
        )
        entity.secretConfigJson = serializeSecretConfig(resolvedSecret)
        val saved = shopRepository.save(entity)
        publishSecretConfigChanged(saved, resolvedSecret)
        return toResponse(saved)
    }

    @Transactional(readOnly = true)
    fun getByShopCode(shopCode: String): ShopResponse {
        val code = shopCode.trim().uppercase()
        val entity = shopRepository.findByShopCode(code)
            ?: throw BusinessException(
                BusinessException.SHOP_NOT_FOUND,
                "店铺不存在: $code",
            )
        return toResponse(entity)
    }

    @Transactional(readOnly = true)
    fun list(
        pageable: Pageable,
        salesPlatform: SalesPlatform? = null,
        status: Int? = null,
        keyword: String? = null,
    ): PageResponse<ShopResponse> {
        return shopRepository.search(salesPlatform, status, keyword, pageable).toResponse(::toResponse)
    }

    @Transactional(readOnly = true)
    fun listActive(): List<ShopResponse> = shopRepository.findActive().map(::toResponse)

    private fun publishSecretConfigChanged(entity: Shop, resolvedConfig: ShopSecretConfig) {
        val event = ShopSecretConfigChanged(
            aggregateId = entity.shopCode,
            payload = ShopSecretConfigChangedPayload(
                shopCode = entity.shopCode,
                shopName = entity.shopName,
                salesPlatform = entity.salesPlatform,
                status = entity.status,
                secretConfig = resolvedConfig,
            ),
        )
        if (eventPublisher.isTransactional) {
            eventPublisher.publish(event)
            log.info(
                "已入队店铺凭证变更事件(outbox): shop={}, platform={}, status={}, authorized={}, secretType={}",
                entity.shopCode,
                entity.salesPlatform,
                entity.status,
                resolvedConfig.authorized,
                resolvedConfig.secret?.secretType,
            )
            return
        }
        val publish: () -> Unit = {
            runCatching { eventPublisher.publish(event) }
                .onSuccess {
                    log.info(
                        "已发布店铺凭证变更事件: shop={}, platform={}, status={}, authorized={}, secretType={}",
                        entity.shopCode,
                        entity.salesPlatform,
                        entity.status,
                        resolvedConfig.authorized,
                        resolvedConfig.secret?.secretType,
                    )
                }
                .onFailure {
                    log.warn(
                        "发布店铺凭证变更事件失败: shop={}, authorized={}, secretType={}, err={}",
                        entity.shopCode,
                        resolvedConfig.authorized,
                        resolvedConfig.secret?.secretType,
                        it.message,
                    )
                }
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

    private fun resolveAndValidateSecretConfig(
        salesPlatform: SalesPlatform,
        incoming: ShopSecretConfig?,
        existing: ShopSecretConfig?,
        preserveIfNull: Boolean,
    ): ShopSecretConfig {
        if (incoming == null) {
            if (!preserveIfNull || existing == null) {
                return ShopSecretConfig()
            }
            val existingSecret = existing.secret
            if (existingSecret != null && existingSecret.supportedPlatform != salesPlatform) {
                throw BusinessException(
                    BusinessException.SHOP_SECRET_CONFIG_INVALID,
                    "现有凭证类型 ${existingSecret.secretType} 与目标销售平台 ${salesPlatform.name} 不匹配，请先调整或清空凭证配置",
                )
            }
            return existing
        }

        val mergedSecret = incoming.secret?.mergeWithExisting(existing?.secret)
        if (mergedSecret != null && mergedSecret.supportedPlatform != salesPlatform) {
            throw BusinessException(
                BusinessException.SHOP_SECRET_CONFIG_INVALID,
                "凭证类型 ${mergedSecret.secretType} 与销售平台 ${salesPlatform.name} 不匹配",
            )
        }
        if (incoming.authorized) {
            if (mergedSecret == null) {
                throw BusinessException(
                    BusinessException.SHOP_SECRET_CONFIG_INVALID,
                    "开启授权开关前请先填写平台凭证配置",
                )
            }
            val missing = mergedSecret.validateForAuthorization()
            if (missing.isNotEmpty()) {
                throw BusinessException(
                    BusinessException.SHOP_SECRET_CONFIG_INVALID,
                    "开启授权失败，缺少必填凭证字段: ${missing.joinToString(", ")}",
                )
            }
        }
        return ShopSecretConfig(authorized = incoming.authorized, secret = mergedSecret)
    }

    private fun parseSecretConfig(rawJson: String?): ShopSecretConfig {
        val json = rawJson?.trim()?.takeIf { it.isNotEmpty() } ?: return ShopSecretConfig()
        return runCatching {
            objectMapper.readValue(json, ShopSecretConfig::class.java)
        }.getOrElse { ex ->
            throw BusinessException(
                BusinessException.SHOP_SECRET_CONFIG_INVALID,
                "店铺凭证配置解析失败: ${ex.message}",
                ex,
            )
        }
    }

    private fun serializeSecretConfig(config: ShopSecretConfig): String? {
        if (!config.authorized && config.secret == null) {
            return null
        }
        return objectMapper.writeValueAsString(config)
    }

    private fun normalizeAndValidateCountry(raw: String?): String? {
        val normalized = raw?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        val check = dictService.validateCodes("COUNTRY_CODE", listOf(normalized))
        if (!check.valid) {
            throw BusinessException(
                BusinessException.DICT_ITEM_NOT_FOUND,
                "无效的国家二字码: $normalized",
            )
        }
        return normalized
    }

    private fun toResponse(entity: Shop): ShopResponse = ShopResponse(
        id = entity.id,
        shopCode = entity.shopCode,
        shopName = entity.shopName,
        salesPlatform = entity.salesPlatform,
        countryCode = entity.countryCode,
        status = entity.status,
        platformConfigJson = entity.platformConfigJson,
        secretConfig = parseSecretConfig(entity.secretConfigJson).masked(),
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
    )
}
