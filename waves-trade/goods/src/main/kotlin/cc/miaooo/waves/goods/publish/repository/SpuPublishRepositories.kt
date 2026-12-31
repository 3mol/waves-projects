package cc.miaooo.waves.goods.publish.repository

import cc.miaooo.waves.common.enum.SpuPublishStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.goods.publish.entity.SpuChannelListing
import cc.miaooo.waves.goods.publish.entity.SpuPublishLog
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface SpuChannelListingRepository : Repository<SpuChannelListing, Long> {
    fun findBySpuCodeAndShopCode(spuCode: String, shopCode: String): SpuChannelListing?
    fun search(
        shopCode: String?,
        spuCode: String?,
        publishStatus: SpuPublishStatus?,
        pageable: Pageable,
    ): Page<SpuChannelListing>
}

interface SpuPublishLogRepository : Repository<SpuPublishLog, Long> {
    fun findByPublishRequestId(publishRequestId: String): SpuPublishLog?
    fun listByListingId(listingId: Long): List<SpuPublishLog>
}
