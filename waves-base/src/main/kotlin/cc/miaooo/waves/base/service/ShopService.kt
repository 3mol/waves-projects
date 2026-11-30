package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.dto.CreateShopRequest
import cc.miaooo.waves.base.dto.ShopResponse
import cc.miaooo.waves.base.dto.UpdateShopRequest
import cc.miaooo.waves.base.entity.Shop
import cc.miaooo.waves.base.repository.ShopRepository
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.exception.BusinessException
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class ShopService(
    private val shopRepository: ShopRepository,
    private val dictService: DictService,
) {

    fun create(request: CreateShopRequest): ShopResponse {
        val code = request.shopCode.trim().uppercase()
        if (shopRepository.existsByShopCode(code)) {
            throw BusinessException(
                BusinessException.SHOP_CODE_DUPLICATE,
                "店铺编码已存在: $code",
            )
        }
        val normalizedCountry = normalizeAndValidateCountry(request.countryCode)
        val entity = Shop().apply {
            shopCode = code
            shopName = request.shopName.trim()
            salesPlatform = request.salesPlatform
            countryCode = normalizedCountry
            status = 1
            platformConfigJson = request.platformConfigJson?.trim()?.takeIf { it.isNotEmpty() }
        }
        return toResponse(shopRepository.save(entity))
    }

    fun update(shopCode: String, request: UpdateShopRequest): ShopResponse {
        val code = shopCode.trim().uppercase()
        val entity = shopRepository.findByShopCode(code)
            ?: throw BusinessException(
                BusinessException.SHOP_NOT_FOUND,
                "店铺不存在: $code",
            )
        val normalizedCountry = normalizeAndValidateCountry(request.countryCode)
        entity.apply {
            shopName = request.shopName.trim()
            salesPlatform = request.salesPlatform
            countryCode = normalizedCountry
            status = request.status
            platformConfigJson = request.platformConfigJson?.trim()?.takeIf { it.isNotEmpty() }
        }
        return toResponse(shopRepository.save(entity))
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
    )
}
