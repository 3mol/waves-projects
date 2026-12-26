package cc.miaooo.waves.ordersync.document

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.document.dto.BatchReplayRequest
import cc.miaooo.waves.ordersync.document.dto.ExternalOrderDocumentResponse
import cc.miaooo.waves.ordersync.document.dto.ExternalProductDocumentResponse
import cc.miaooo.waves.ordersync.document.dto.ReplayRequest
import cc.miaooo.waves.ordersync.document.dto.ReplayResultResponse
import cc.miaooo.waves.ordersync.security.OrderSyncPermission
import cc.miaooo.waves.ordersync.security.RequirePermission
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDateTime

@RestController
@RequestMapping("/api/sync")
class ExternalDocumentController(
    private val orderDocumentSyncService: OrderDocumentSyncService,
    private val productSyncService: ProductSyncService,
) {

    @RequirePermission(OrderSyncPermission.SYNC_DOCUMENT_READ)
    @GetMapping("/external-orders")
    fun listExternalOrders(
        @RequestParam(required = false) shopCode: String? = null,
        @RequestParam(required = false) salesPlatform: SalesPlatform? = null,
        @RequestParam(required = false) status: DocumentProjectionStatus? = null,
        @RequestParam(required = false) externalOrderId: String? = null,
        @RequestParam(required = false) fetchedFrom: LocalDateTime? = null,
        @RequestParam(required = false) fetchedTo: LocalDateTime? = null,
        @RequestParam(defaultValue = "0") page: Int = 0,
        @RequestParam(defaultValue = "20") size: Int = 20,
    ): ResponseDto<PageResponse<ExternalOrderDocumentResponse>> =
        ResponseDto.success(
            orderDocumentSyncService.list(
                shopCode, salesPlatform, status, externalOrderId, fetchedFrom, fetchedTo,
                PageRequest.of(page, size.coerceIn(1, 100)),
            ),
        )

    @RequirePermission(OrderSyncPermission.SYNC_DOCUMENT_READ)
    @GetMapping("/external-orders/{id}")
    fun getExternalOrder(@PathVariable id: Long): ResponseDto<ExternalOrderDocumentResponse> =
        ResponseDto.success(orderDocumentSyncService.getById(id))

    @RequirePermission(OrderSyncPermission.SYNC_REPLAY)
    @PostMapping("/external-orders/{id}/replay")
    fun replayExternalOrder(
        @PathVariable id: Long,
        @RequestBody(required = false) request: ReplayRequest? = null,
    ): ResponseDto<ExternalOrderDocumentResponse> =
        ResponseDto.success(orderDocumentSyncService.replayById(id, request?.forceReplay ?: true))

    @RequirePermission(OrderSyncPermission.SYNC_REPLAY)
    @PostMapping("/external-orders/replay")
    fun replayExternalOrdersBatch(
        @RequestBody request: BatchReplayRequest,
    ): ResponseDto<ReplayResultResponse> =
        ResponseDto.success(orderDocumentSyncService.replayBatch(request))

    @RequirePermission(OrderSyncPermission.SYNC_DOCUMENT_READ)
    @GetMapping("/external-products")
    fun listExternalProducts(
        @RequestParam(required = false) shopCode: String? = null,
        @RequestParam(required = false) salesPlatform: SalesPlatform? = null,
        @RequestParam(required = false) status: DocumentProjectionStatus? = null,
        @RequestParam(required = false) externalProductId: String? = null,
        @RequestParam(required = false) fetchedFrom: LocalDateTime? = null,
        @RequestParam(required = false) fetchedTo: LocalDateTime? = null,
        @RequestParam(defaultValue = "0") page: Int = 0,
        @RequestParam(defaultValue = "20") size: Int = 20,
    ): ResponseDto<PageResponse<ExternalProductDocumentResponse>> =
        ResponseDto.success(
            productSyncService.list(
                shopCode, salesPlatform, status, externalProductId, fetchedFrom, fetchedTo,
                PageRequest.of(page, size.coerceIn(1, 100)),
            ),
        )

    @RequirePermission(OrderSyncPermission.SYNC_DOCUMENT_READ)
    @GetMapping("/external-products/{id}")
    fun getExternalProduct(@PathVariable id: Long): ResponseDto<ExternalProductDocumentResponse> =
        ResponseDto.success(productSyncService.getById(id))

    @RequirePermission(OrderSyncPermission.SYNC_REPLAY)
    @PostMapping("/external-products/{id}/replay")
    fun replayExternalProduct(
        @PathVariable id: Long,
        @RequestBody(required = false) request: ReplayRequest? = null,
    ): ResponseDto<ExternalProductDocumentResponse> =
        ResponseDto.success(productSyncService.replayById(id, request?.forceReplay ?: true))

    @RequirePermission(OrderSyncPermission.SYNC_REPLAY)
    @PostMapping("/external-products/replay")
    fun replayExternalProductsBatch(
        @RequestBody request: BatchReplayRequest,
    ): ResponseDto<ReplayResultResponse> =
        ResponseDto.success(productSyncService.replayBatch(request))
}
