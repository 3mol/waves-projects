package cc.miaooo.waves.ordersync.document.repository

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.ordersync.document.DocumentProjectionStatus
import cc.miaooo.waves.ordersync.document.entity.ExternalOrderDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductSkuIndex
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import java.time.LocalDateTime

interface ExternalOrderDocumentRepository : Repository<ExternalOrderDocument, Long> {
    fun findByShopCodeAndExternalOrderId(shopCode: String, externalOrderId: String): ExternalOrderDocument?
    fun search(
        shopCode: String?,
        salesPlatform: SalesPlatform?,
        status: DocumentProjectionStatus?,
        externalOrderId: String?,
        fetchedFrom: LocalDateTime?,
        fetchedTo: LocalDateTime?,
        pageable: Pageable,
    ): Page<ExternalOrderDocument>
}

interface ExternalProductDocumentRepository : Repository<ExternalProductDocument, Long> {
    fun findByShopCodeAndExternalProductId(shopCode: String, externalProductId: String): ExternalProductDocument?
    fun search(
        shopCode: String?,
        salesPlatform: SalesPlatform?,
        status: DocumentProjectionStatus?,
        externalProductId: String?,
        fetchedFrom: LocalDateTime?,
        fetchedTo: LocalDateTime?,
        pageable: Pageable,
    ): Page<ExternalProductDocument>
}

interface ExternalProductSkuIndexRepository : Repository<ExternalProductSkuIndex, Long> {
    fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): ExternalProductSkuIndex?
}
