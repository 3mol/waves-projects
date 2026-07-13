package cc.miaooo.waves.goods.client

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.client.dto.CreateSingleSkuClientRequest
import cc.miaooo.waves.goods.client.dto.GoodsClientResponse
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

    /** 列出所有在售（ON_SALE）的平台 SKU（商品刊登）。供订单同步器使用。 */
    @GetMapping("/api/goods/on-sale")
    fun listOnSaleGoods(): ResponseDto<List<GoodsClientResponse>>

    /** 按平台 SKU 编码查商品。供订单服务解析 platformSku → productSku。 */
    @GetMapping("/api/goods/by-platform-sku/{platformSku}")
    fun getGoodsByPlatformSku(@PathVariable("platformSku") platformSku: String): ResponseDto<GoodsClientResponse>
}
