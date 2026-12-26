package cc.miaooo.waves.ordersync.publish

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.publish.dto.ProductPublishRecordResponse
import cc.miaooo.waves.ordersync.publish.dto.PublishMetadataResponse
import cc.miaooo.waves.ordersync.security.OrderSyncPermission
import cc.miaooo.waves.ordersync.security.RequirePermission
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/sync")
class ProductPublishController(
    private val productPublishService: ProductPublishService,
) {

    @RequirePermission(OrderSyncPermission.SYNC_READ)
    @GetMapping("/publish-metadata")
    fun fetchPublishMetadata(
        @RequestParam shopCode: String,
        @RequestParam(required = false) salesPlatform: SalesPlatform? = null,
        @RequestParam(defaultValue = "false") refresh: Boolean = false,
    ): ResponseDto<PublishMetadataResponse> =
        ResponseDto.success(productPublishService.fetchPublishMetadata(shopCode, salesPlatform, refresh))

    @RequirePermission(OrderSyncPermission.SYNC_WRITEBACK_READ)
    @GetMapping("/product-publishes")
    fun listProductPublishes(
        @RequestParam(required = false) shopCode: String? = null,
        @RequestParam(required = false) spuCode: String? = null,
        @RequestParam(required = false) status: ProductPublishRecordStatus? = null,
        @RequestParam(defaultValue = "0") page: Int = 0,
        @RequestParam(defaultValue = "20") size: Int = 20,
    ): ResponseDto<PageResponse<ProductPublishRecordResponse>> =
        ResponseDto.success(
            productPublishService.list(
                shopCode = shopCode,
                spuCode = spuCode,
                status = status,
                pageable = PageRequest.of(page, size.coerceIn(1, 100)),
            ),
        )

    @RequirePermission(OrderSyncPermission.SYNC_WRITEBACK_WRITE)
    @PostMapping("/product-publishes/{publishRequestId}/retry")
    fun retryProductPublish(
        @PathVariable publishRequestId: String,
    ): ResponseDto<ProductPublishRecordResponse> =
        ResponseDto.success(productPublishService.retryByRequestId(publishRequestId))
}
