package cc.miaooo.waves.ordersync.publish.repository.jpa

import cc.miaooo.waves.ordersync.publish.ProductPublishRecordStatus
import cc.miaooo.waves.ordersync.publish.entity.ProductPublishRecord
import cc.miaooo.waves.ordersync.publish.repository.ProductPublishRecordRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

@Profile("db")
interface JpaProductPublishRecordInner : JpaRepository<ProductPublishRecord, Long> {
    fun findByPublishRequestId(publishRequestId: String): ProductPublishRecord?

    @Query(
        """
        SELECT r FROM ProductPublishRecord r
        WHERE (:shopCode IS NULL OR r.shopCode = :shopCode)
          AND (:spuCode IS NULL OR r.spuCode = :spuCode)
          AND (:status IS NULL OR r.status = :status)
        ORDER BY r.updatedAt DESC
        """,
    )
    fun search(
        @Param("shopCode") shopCode: String?,
        @Param("spuCode") spuCode: String?,
        @Param("status") status: ProductPublishRecordStatus?,
        pageable: Pageable,
    ): Page<ProductPublishRecord>
}

@Repository
@Profile("db")
class JpaProductPublishRecordRepositoryAdapter(
    private val inner: JpaProductPublishRecordInner,
) : ProductPublishRecordRepository {
    override fun save(entity: ProductPublishRecord): ProductPublishRecord = inner.save(entity)
    override fun findById(id: Long): ProductPublishRecord? = inner.findById(id).orElse(null)
    override fun findAll(): List<ProductPublishRecord> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<ProductPublishRecord> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        if (!inner.existsById(id)) return false
        inner.deleteById(id)
        return true
    }

    override fun findByPublishRequestId(publishRequestId: String): ProductPublishRecord? =
        inner.findByPublishRequestId(publishRequestId.trim())

    override fun search(
        shopCode: String?,
        spuCode: String?,
        status: ProductPublishRecordStatus?,
        pageable: Pageable,
    ): Page<ProductPublishRecord> = inner.search(
        shopCode = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
        spuCode = spuCode?.trim()?.takeIf { it.isNotEmpty() },
        status = status,
        pageable = pageable,
    )
}
