package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.goods.dto.BindShopRequest
import cc.miaooo.waves.goods.dto.CreateGoodsRequest
import cc.miaooo.waves.goods.dto.GoodsResponse
import cc.miaooo.waves.goods.dto.LinkSkuRequest
import cc.miaooo.waves.goods.dto.UpdateGoodsStatusRequest
import cc.miaooo.waves.goods.security.GoodsPermission
import cc.miaooo.waves.goods.security.RequirePermission
import cc.miaooo.waves.goods.service.GoodsService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/goods")
class GoodsController(private val goodsService: GoodsService) {

    @RequirePermission(GoodsPermission.ITEM_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateGoodsRequest): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.createGoods(request))
    }

    @RequirePermission(GoodsPermission.ITEM_READ)
    @GetMapping("/{id}")
    fun getById(@PathVariable id: Long): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.getGoodsById(id))
    }

    @RequirePermission(GoodsPermission.ITEM_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) shopCode: String? = null,
        @RequestParam(required = false) salesPlatform: String? = null,
        @RequestParam(required = false) salesStatus: SalesStatus? = null,
    ): ResponseDto<PageResponse<GoodsResponse>> {
        return ResponseDto.success(
            goodsService.listGoods(PageRequest.of(page, size), shopCode, salesPlatform, salesStatus),
        )
    }

    @RequirePermission(GoodsPermission.ITEM_READ)
    @GetMapping("/by-sku/{skuCode}")
    fun listBySku(@PathVariable skuCode: String): ResponseDto<List<GoodsResponse>> {
        return ResponseDto.success(goodsService.listGoodsBySkuCode(skuCode))
    }

    @RequirePermission(GoodsPermission.ITEM_READ)
    @GetMapping("/on-sale")
    fun listOnSale(): ResponseDto<List<GoodsResponse>> {
        return ResponseDto.success(goodsService.listOnSale())
    }

    @RequirePermission(GoodsPermission.ITEM_READ)
    @GetMapping("/by-shop/{shopCode}")
    fun listByShop(
        @PathVariable shopCode: String,
        @RequestParam(required = false) salesStatus: SalesStatus? = null,
    ): ResponseDto<List<GoodsResponse>> {
        return ResponseDto.success(goodsService.listGoodsByShop(shopCode, salesStatus))
    }

    @RequirePermission(GoodsPermission.ITEM_READ)
    @GetMapping("/by-shop/{shopCode}/platform-sku/{platformSku}")
    fun getByShopAndPlatformSku(
        @PathVariable shopCode: String,
        @PathVariable platformSku: String,
    ): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.findByShopAndPlatformSku(shopCode, platformSku))
    }

    @RequirePermission(GoodsPermission.ITEM_READ)
    @GetMapping("/by-platform-sku/{platformSku}")
    fun getByPlatformSku(@PathVariable platformSku: String): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.findByPlatformSku(platformSku))
    }

    @RequirePermission(GoodsPermission.ITEM_WRITE)
    @PutMapping("/{id}/status")
    fun updateStatus(
        @PathVariable id: Long,
        @Valid @RequestBody request: UpdateGoodsStatusRequest,
    ): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.updateStatus(id, request.salesStatus))
    }

    @RequirePermission(GoodsPermission.ITEM_WRITE)
    @PutMapping("/{id}/link-sku")
    fun linkSku(
        @PathVariable id: Long,
        @Valid @RequestBody request: LinkSkuRequest,
    ): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.linkSku(id, request.relatedSkuCode))
    }

    @RequirePermission(GoodsPermission.ITEM_WRITE)
    @PutMapping("/{id}/bind-shop")
    fun bindShop(
        @PathVariable id: Long,
        @Valid @RequestBody request: BindShopRequest,
    ): ResponseDto<GoodsResponse> {
        return ResponseDto.success(goodsService.bindShop(id, request))
    }
}
