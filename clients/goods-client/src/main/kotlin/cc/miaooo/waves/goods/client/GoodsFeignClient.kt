package cc.miaooo.waves.goods.client

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.goods.client.dto.CreateSingleSkuClientRequest
import cc.miaooo.waves.goods.client.dto.GoodsClientResponse
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam

@FeignClient(name = "waves-goods", url = "\${goods.service.url:http://waves-goods:8080}")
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

    /** 按平台 SKU 编码查商品。兼容快捷查询，跨店重复会返回 1021。 */
    @GetMapping("/api/goods/by-platform-sku/{platformSku}")
    fun getGoodsByPlatformSku(@PathVariable("platformSku") platformSku: String): ResponseDto<GoodsClientResponse>

    /** 按内部 SKU 编码列出所有关联的平台商品刊登。供渠道库存重算服务使用。 */
    @GetMapping("/api/goods/by-sku/{skuCode}")
    fun listGoodsBySkuCode(@PathVariable("skuCode") skuCode: String): ResponseDto<List<GoodsClientResponse>>

    /** 按店铺编码列出商品刊登（支持按 salesStatus 过滤）。 */
    @GetMapping("/api/goods/by-shop/{shopCode}")
    fun listGoodsByShop(
        @PathVariable("shopCode") shopCode: String,
        @RequestParam(value = "salesStatus", required = false) salesStatus: SalesStatus?,
    ): ResponseDto<List<GoodsClientResponse>>

    /** 按 (shopCode, platformSku) 精确查询平台商品刊登。 */
    @GetMapping("/api/goods/by-shop/{shopCode}/platform-sku/{platformSku}")
    fun getGoodsByShopAndPlatformSku(
        @PathVariable("shopCode") shopCode: String,
        @PathVariable("platformSku") platformSku: String,
    ): ResponseDto<GoodsClientResponse>
}
