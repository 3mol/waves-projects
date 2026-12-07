package cc.miaooo.waves.goods.service

import cc.miaooo.waves.base.client.BaseShopFeignClient
import cc.miaooo.waves.base.client.dto.ShopClientResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

interface GoodsBaseShopValidator {
    fun resolveShop(shopCode: String): ShopClientResponse?
}

object NoOpGoodsBaseShopValidator : GoodsBaseShopValidator {
    override fun resolveShop(shopCode: String): ShopClientResponse? = null
}

@Component
class FeignGoodsBaseShopValidator(
    private val baseShopFeignClient: BaseShopFeignClient,
    @Value("\${waves.base.validation.enabled:false}")
    private val validationEnabled: Boolean = false,
) : GoodsBaseShopValidator {

    override fun resolveShop(shopCode: String): ShopClientResponse? {
        if (!validationEnabled) return null
        return baseShopFeignClient.getByShopCode(shopCode).unwrapOrThrow()
    }
}
