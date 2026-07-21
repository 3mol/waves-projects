package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.dto.*
import cc.miaooo.waves.goods.service.GoodsService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/goods")
class GoodsController(private val goodsService: GoodsService) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreateGoodsRequest): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.createGoods(request))
    }

    @GetMapping("/{id}")
    fun getById(@PathVariable id: Long): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.getGoodsById(id))
    }

    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<GoodsResponse>> {
        return ResponseDto.success(goodsService.listGoods(PageRequest.of(page, size)))
    }

    @GetMapping("/by-sku/{skuCode}")
    fun listBySku(@PathVariable skuCode: String): ResponseDto<List<GoodsResponse>> {
        return ResponseDto.success(goodsService.listGoodsBySkuCode(skuCode))
    }

    @GetMapping("/on-sale")
    fun listOnSale(): ResponseDto<List<GoodsResponse>> {
        return ResponseDto.success(goodsService.listOnSale())
    }

    @GetMapping("/by-platform-sku/{platformSku}")
    fun getByPlatformSku(@PathVariable platformSku: String): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.findByPlatformSku(platformSku))
    }

    @PutMapping("/{id}/status")
    fun updateStatus(@PathVariable id: Long, @Valid @RequestBody request: UpdateGoodsStatusRequest): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.updateStatus(id, request.salesStatus))
    }

    @PutMapping("/{id}/link-sku")
    fun linkSku(@PathVariable id: Long, @Valid @RequestBody request: LinkSkuRequest): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.linkSku(id, request.relatedSkuCode))
    }

}
