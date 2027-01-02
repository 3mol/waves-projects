package cc.miaooo.waves.goods.sourcing.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraft
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraftStatus
import cc.miaooo.waves.goods.sourcing.entity.SourcingJob
import cc.miaooo.waves.goods.sourcing.entity.SourcingJobStatus
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface SourcingJobRepository : Repository<SourcingJob, Long> {
    fun findByJobCode(jobCode: String): SourcingJob?
    fun listByStatus(status: SourcingJobStatus): List<SourcingJob>
    fun search(
        status: SourcingJobStatus?,
        provider: String?,
        pageable: Pageable,
    ): Page<SourcingJob>
}

interface SourcingDraftRepository : Repository<SourcingDraft, Long> {
    fun findByDraftCode(draftCode: String): SourcingDraft?
    fun findBySourcePlatformAndSourceOfferId(sourcePlatform: String, sourceOfferId: String): SourcingDraft?
    fun search(
        draftStatus: SourcingDraftStatus?,
        keyword: String?,
        sourceOfferId: String?,
        jobCode: String?,
        pageable: Pageable,
    ): Page<SourcingDraft>
}
