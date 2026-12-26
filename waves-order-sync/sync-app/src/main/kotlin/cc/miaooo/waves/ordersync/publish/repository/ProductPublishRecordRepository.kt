package cc.miaooo.waves.ordersync.publish.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.ordersync.publish.ProductPublishRecordStatus
import cc.miaooo.waves.ordersync.publish.entity.ProductPublishRecord
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface ProductPublishRecordRepository : Repository<ProductPublishRecord, Long> {
    fun findByPublishRequestId(publishRequestId: String): ProductPublishRecord?
    fun search(
        shopCode: String?,
        spuCode: String?,
        status: ProductPublishRecordStatus?,
        pageable: Pageable,
    ): Page<ProductPublishRecord>
}
