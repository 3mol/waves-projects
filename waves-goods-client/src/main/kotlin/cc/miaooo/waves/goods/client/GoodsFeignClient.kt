package cc.miaooo.waves.goods.client

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable

@FeignClient(name = "waves-goods", url = "\${goods.service.url:http://localhost:8081}")
interface GoodsFeignClient {

    @GetMapping("/api/sku")
    fun listSkus(): ResponseDto<List<SkuClientResponse>>

    @GetMapping("/api/sku/{id}")
    fun getSkuById(@PathVariable("id") id: Long): ResponseDto<SkuClientResponse>
}
