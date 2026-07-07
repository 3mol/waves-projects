package cc.miaooo.waves.goods.client

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.client.dto.CreateSingleSkuClientRequest
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody

@FeignClient(name = "waves-goods", url = "\${goods.service.url:http://localhost:8081}")
interface GoodsFeignClient {

    @GetMapping("/api/sku")
    fun listSkus(): ResponseDto<List<SkuClientResponse>>

    @GetMapping("/api/sku/{id}")
    fun getSkuById(@PathVariable("id") id: Long): ResponseDto<SkuClientResponse>

    /** 创建单品 SKU。返回值含服务端分配的 id；调用方按需读 code/message 判断成败。 */
    @PostMapping("/api/sku/single")
    fun createSingleSku(@RequestBody request: CreateSingleSkuClientRequest): ResponseDto<SkuClientResponse>
}
