package cc.miaooo.waves.goods.sourcing.repository.jpa

import cc.miaooo.waves.goods.sourcing.entity.SourcingDraft
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraftStatus
import cc.miaooo.waves.goods.sourcing.entity.SourcingJob
import cc.miaooo.waves.goods.sourcing.entity.SourcingJobStatus
import cc.miaooo.waves.goods.sourcing.repository.SourcingDraftRepository
import cc.miaooo.waves.goods.sourcing.repository.SourcingJobRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

@Profile("db")
interface JpaSourcingJobInner : JpaRepository<SourcingJob, Long> {
    fun findByJobCode(jobCode: String): SourcingJob?
    fun findByStatusOrderByCreatedAtAsc(status: SourcingJobStatus): List<SourcingJob>

    @Query(
        """
        SELECT j FROM SourcingJob j
        WHERE (:status IS NULL OR j.status = :status)
          AND (:provider IS NULL OR UPPER(j.provider) = :provider)
        ORDER BY j.updatedAt DESC
        """,
    )
    fun search(
        @Param("status") status: SourcingJobStatus?,
        @Param("provider") provider: String?,
        pageable: Pageable,
    ): Page<SourcingJob>
}

@Repository
@Profile("db")
class JpaSourcingJobRepositoryAdapter(
    private val inner: JpaSourcingJobInner,
) : SourcingJobRepository {
    override fun save(entity: SourcingJob): SourcingJob = inner.save(entity)
    override fun findById(id: Long): SourcingJob? = inner.findById(id).orElse(null)
    override fun findAll(): List<SourcingJob> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<SourcingJob> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        if (!inner.existsById(id)) return false
        inner.deleteById(id)
        return true
    }

    override fun findByJobCode(jobCode: String): SourcingJob? = inner.findByJobCode(jobCode.trim())

    override fun listByStatus(status: SourcingJobStatus): List<SourcingJob> =
        inner.findByStatusOrderByCreatedAtAsc(status)

    override fun search(
        status: SourcingJobStatus?,
        provider: String?,
        pageable: Pageable,
    ): Page<SourcingJob> = inner.search(
        status = status,
        provider = provider?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
        pageable = pageable,
    )
}

@Profile("db")
interface JpaSourcingDraftInner : JpaRepository<SourcingDraft, Long> {
    fun findByDraftCode(draftCode: String): SourcingDraft?
    fun findBySourcePlatformAndSourceOfferId(sourcePlatform: String, sourceOfferId: String): SourcingDraft?

    @Query(
        """
        SELECT d FROM SourcingDraft d
        WHERE (:draftStatus IS NULL OR d.draftStatus = :draftStatus)
          AND (:sourceOfferId IS NULL OR d.sourceOfferId = :sourceOfferId)
          AND (:jobCode IS NULL OR d.latestJobCode = :jobCode)
          AND (
            :keyword IS NULL
            OR LOWER(d.title) LIKE CONCAT('%', :keyword, '%')
            OR LOWER(COALESCE(d.titleTranslated, '')) LIKE CONCAT('%', :keyword, '%')
            OR LOWER(d.sourceOfferId) LIKE CONCAT('%', :keyword, '%')
            OR LOWER(d.draftCode) LIKE CONCAT('%', :keyword, '%')
          )
        ORDER BY d.updatedAt DESC
        """,
    )
    fun search(
        @Param("draftStatus") draftStatus: SourcingDraftStatus?,
        @Param("keyword") keyword: String?,
        @Param("sourceOfferId") sourceOfferId: String?,
        @Param("jobCode") jobCode: String?,
        pageable: Pageable,
    ): Page<SourcingDraft>
}

@Repository
@Profile("db")
class JpaSourcingDraftRepositoryAdapter(
    private val inner: JpaSourcingDraftInner,
) : SourcingDraftRepository {
    override fun save(entity: SourcingDraft): SourcingDraft = inner.save(entity)
    override fun findById(id: Long): SourcingDraft? = inner.findById(id).orElse(null)
    override fun findAll(): List<SourcingDraft> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<SourcingDraft> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        if (!inner.existsById(id)) return false
        inner.deleteById(id)
        return true
    }

    override fun findByDraftCode(draftCode: String): SourcingDraft? = inner.findByDraftCode(draftCode.trim())

    override fun findBySourcePlatformAndSourceOfferId(sourcePlatform: String, sourceOfferId: String): SourcingDraft? =
        inner.findBySourcePlatformAndSourceOfferId(sourcePlatform.trim().lowercase(), sourceOfferId.trim())

    override fun search(
        draftStatus: SourcingDraftStatus?,
        keyword: String?,
        sourceOfferId: String?,
        jobCode: String?,
        pageable: Pageable,
    ): Page<SourcingDraft> = inner.search(
        draftStatus = draftStatus,
        keyword = keyword?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
        sourceOfferId = sourceOfferId?.trim()?.takeIf { it.isNotEmpty() },
        jobCode = jobCode?.trim()?.takeIf { it.isNotEmpty() },
        pageable = pageable,
    )
}
