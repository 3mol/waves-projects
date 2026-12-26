package cc.miaooo.waves.goods.publish.repository.jpa

import cc.miaooo.waves.common.enum.SpuPublishStatus
import cc.miaooo.waves.goods.publish.entity.SpuChannelListing
import cc.miaooo.waves.goods.publish.entity.SpuPublishLog
import cc.miaooo.waves.goods.publish.repository.SpuChannelListingRepository
import cc.miaooo.waves.goods.publish.repository.SpuPublishLogRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

@Profile("db")
interface JpaSpuChannelListingInner : JpaRepository<SpuChannelListing, Long> {
    fun findBySpuCodeAndShopCode(spuCode: String, shopCode: String): SpuChannelListing?

    @Query(
        """
        SELECT l FROM SpuChannelListing l
        WHERE (:shopCode IS NULL OR l.shopCode = :shopCode)
          AND (:spuCode IS NULL OR l.spuCode = :spuCode)
          AND (:publishStatus IS NULL OR l.publishStatus = :publishStatus)
        ORDER BY l.updatedAt DESC
        """,
    )
    fun search(
        @Param("shopCode") shopCode: String?,
        @Param("spuCode") spuCode: String?,
        @Param("publishStatus") publishStatus: SpuPublishStatus?,
        pageable: Pageable,
    ): Page<SpuChannelListing>
}

@Repository
@Profile("db")
class JpaSpuChannelListingRepositoryAdapter(
    private val inner: JpaSpuChannelListingInner,
) : SpuChannelListingRepository {
    override fun save(entity: SpuChannelListing): SpuChannelListing = inner.save(entity)
    override fun findById(id: Long): SpuChannelListing? = inner.findById(id).orElse(null)
    override fun findAll(): List<SpuChannelListing> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<SpuChannelListing> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        if (!inner.existsById(id)) return false
        inner.deleteById(id)
        return true
    }

    override fun findBySpuCodeAndShopCode(spuCode: String, shopCode: String): SpuChannelListing? =
        inner.findBySpuCodeAndShopCode(spuCode.trim(), shopCode.trim().uppercase())

    override fun search(
        shopCode: String?,
        spuCode: String?,
        publishStatus: SpuPublishStatus?,
        pageable: Pageable,
    ): Page<SpuChannelListing> = inner.search(
        shopCode = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
        spuCode = spuCode?.trim()?.takeIf { it.isNotEmpty() },
        publishStatus = publishStatus,
        pageable = pageable,
    )
}

@Profile("db")
interface JpaSpuPublishLogInner : JpaRepository<SpuPublishLog, Long> {
    fun findByPublishRequestId(publishRequestId: String): SpuPublishLog?
    fun findByListingIdOrderByStartedAtDesc(listingId: Long): List<SpuPublishLog>
}

@Repository
@Profile("db")
class JpaSpuPublishLogRepositoryAdapter(
    private val inner: JpaSpuPublishLogInner,
) : SpuPublishLogRepository {
    override fun save(entity: SpuPublishLog): SpuPublishLog = inner.save(entity)
    override fun findById(id: Long): SpuPublishLog? = inner.findById(id).orElse(null)
    override fun findAll(): List<SpuPublishLog> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<SpuPublishLog> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        if (!inner.existsById(id)) return false
        inner.deleteById(id)
        return true
    }

    override fun findByPublishRequestId(publishRequestId: String): SpuPublishLog? =
        inner.findByPublishRequestId(publishRequestId.trim())

    override fun listByListingId(listingId: Long): List<SpuPublishLog> =
        inner.findByListingIdOrderByStartedAtDesc(listingId)
}
