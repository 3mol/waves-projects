package cc.miaooo.waves.goods.publish

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SpuPublishStatus
import cc.miaooo.waves.goods.publish.dto.PrecheckSpuListingRequest
import cc.miaooo.waves.goods.publish.dto.PublishPrecheckResponse
import cc.miaooo.waves.goods.publish.dto.SaveSpuListingRequest
import cc.miaooo.waves.goods.publish.dto.SpuChannelListingResponse
import cc.miaooo.waves.goods.publish.dto.SpuPublishLogResponse
import cc.miaooo.waves.goods.security.GoodsPermission
import cc.miaooo.waves.goods.security.RequirePermission
import cc.miaooo.waves.goods.util.AssetUrlResolver
import jakarta.servlet.http.HttpServletRequest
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
@RequestMapping("/api/goods/spu-listings")
class SpuPublishController(
    private val spuPublishService: SpuPublishService,
) {

    @RequirePermission(GoodsPermission.ITEM_READ)
    @GetMapping
    fun list(
        @RequestParam(required = false) shopCode: String? = null,
        @RequestParam(required = false) spuCode: String? = null,
        @RequestParam(required = false) publishStatus: SpuPublishStatus? = null,
        @RequestParam(defaultValue = "0") page: Int = 0,
        @RequestParam(defaultValue = "20") size: Int = 20,
    ): ResponseDto<PageResponse<SpuChannelListingResponse>> =
        ResponseDto.success(
            spuPublishService.listListings(shopCode, spuCode, publishStatus, PageRequest.of(page, size.coerceIn(1, 100))),
        )

    @RequirePermission(GoodsPermission.ITEM_WRITE)
    @GetMapping("/prepare")
    fun prepare(
        @RequestParam spuCode: String,
        @RequestParam shopCode: String,
        @RequestParam(required = false) salesPlatform: SalesPlatform? = null,
        httpRequest: HttpServletRequest? = null,
    ): ResponseDto<SpuChannelListingResponse> =
        ResponseDto.success(
            spuPublishService.prepare(spuCode, shopCode, salesPlatform, AssetUrlResolver.extractRequestOrigin(httpRequest)),
        )

    @RequirePermission(GoodsPermission.ITEM_READ)
    @GetMapping("/{id}")
    fun getById(
        @PathVariable id: Long,
        httpRequest: HttpServletRequest? = null,
    ): ResponseDto<SpuChannelListingResponse> =
        ResponseDto.success(spuPublishService.getById(id, AssetUrlResolver.extractRequestOrigin(httpRequest)))

    @RequirePermission(GoodsPermission.ITEM_WRITE)
    @PutMapping("/{id}")
    fun saveDraft(
        @PathVariable id: Long,
        @RequestBody request: SaveSpuListingRequest,
        httpRequest: HttpServletRequest? = null,
    ): ResponseDto<SpuChannelListingResponse> =
        ResponseDto.success(spuPublishService.saveDraft(id, request, AssetUrlResolver.extractRequestOrigin(httpRequest)))

    @RequirePermission(GoodsPermission.ITEM_WRITE)
    @PostMapping("/{id}/sync-skus")
    fun syncSkus(@PathVariable id: Long): ResponseDto<SpuChannelListingResponse> =
        ResponseDto.success(spuPublishService.syncSkus(id))

    @RequirePermission(GoodsPermission.ITEM_READ)
    @PostMapping("/{id}/precheck")
    fun precheck(
        @PathVariable id: Long,
        @RequestBody(required = false) request: PrecheckSpuListingRequest? = null,
        httpRequest: HttpServletRequest? = null,
    ): ResponseDto<PublishPrecheckResponse> =
        ResponseDto.success(
            spuPublishService.precheck(id, request?.channelSnapshot, AssetUrlResolver.extractRequestOrigin(httpRequest)),
        )

    @RequirePermission(GoodsPermission.ITEM_WRITE)
    @PostMapping("/{id}/publish")
    fun publish(
        @PathVariable id: Long,
        @RequestBody(required = false) request: PrecheckSpuListingRequest? = null,
        httpRequest: HttpServletRequest? = null,
    ): ResponseDto<SpuChannelListingResponse> =
        ResponseDto.success(
            spuPublishService.publish(
                id = id,
                snapshot = request?.channelSnapshot,
                requestOrigin = AssetUrlResolver.extractRequestOrigin(httpRequest),
            ),
        )

    @RequirePermission(GoodsPermission.ITEM_WRITE)
    @PostMapping("/{id}/unpublish")
    fun unpublish(@PathVariable id: Long): ResponseDto<SpuChannelListingResponse> =
        ResponseDto.success(spuPublishService.unpublish(id))

    @RequirePermission(GoodsPermission.ITEM_READ)
    @GetMapping("/{id}/logs")
    fun listLogs(@PathVariable id: Long): ResponseDto<List<SpuPublishLogResponse>> =
        ResponseDto.success(spuPublishService.listLogs(id))
}
