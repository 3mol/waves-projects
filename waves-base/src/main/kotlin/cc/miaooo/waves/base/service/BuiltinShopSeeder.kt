package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.entity.Shop
import cc.miaooo.waves.base.repository.ShopRepository
import cc.miaooo.waves.common.enum.SalesPlatform
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

@Component
@Profile("in-memory")
class BuiltinShopSeeder(
    private val shopRepository: ShopRepository,
) : ApplicationRunner {

    override fun run(args: ApplicationArguments?) {
        seedAll()
    }

    fun seedAll() {
        if (!shopRepository.existsByShopCode(DEFAULT_SHOP_CODE)) {
            shopRepository.save(
                Shop().apply {
                    shopCode = DEFAULT_SHOP_CODE
                    shopName = DEFAULT_SHOP_NAME
                    salesPlatform = SalesPlatform.INDEPENDENT
                    status = 1
                },
            )
        }
    }

    companion object {
        const val DEFAULT_SHOP_CODE = "WAVESSHOP"
        const val DEFAULT_SHOP_NAME = "WavesShop"
    }
}
