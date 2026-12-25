package cc.miaooo.waves.base.client

import cc.miaooo.waves.base.client.dto.ShopClientResponse
import cc.miaooo.waves.common.dto.ResponseDto
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable

@FeignClient(
    name = "waves-base",
    contextId = "baseShopFeignClient",
    url = "\${base.service.url:http://waves-base:8080}",
)
interface BaseShopFeignClient {

    @GetMapping("/api/base/shops/{shopCode}")
    fun getByShopCode(
        @PathVariable("shopCode") shopCode: String,
    ): ResponseDto<ShopClientResponse>

    @GetMapping("/api/base/shops/active")
    fun listActiveShops(): ResponseDto<List<ShopClientResponse>>
}
