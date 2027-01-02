package cc.miaooo.waves.goods.sourcing.repository

import cc.miaooo.waves.goods.sourcing.entity.SourcingDraft
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraftStatus
import cc.miaooo.waves.goods.sourcing.entity.SourcingJob
import cc.miaooo.waves.goods.sourcing.entity.SourcingJobStatus
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Repository
@Profile("!db")
class InMemorySourcingJobRepository : SourcingJobRepository {

    private val store = ConcurrentHashMap<Long, SourcingJob>()
    private val seq = AtomicLong(1L)

    override fun save(entity: SourcingJob): SourcingJob {
        val id = entity.id ?: seq.getAndIncrement()
        entity.id = id
        entity.updatedAt = LocalDateTime.now()
        store[id] = entity
        return entity
    }

    override fun findById(id: Long): SourcingJob? = store[id]

    override fun findAll(): List<SourcingJob> = store.values.toList()

    override fun findAll(pageable: Pageable): Page<SourcingJob> =
        paginate(store.values.sortedByDescending { it.id ?: 0L }, pageable)

    override fun deleteById(id: Long): Boolean = store.remove(id) != null

    override fun findByJobCode(jobCode: String): SourcingJob? {
        val norm = jobCode.trim()
        return store.values.firstOrNull { it.jobCode == norm }
    }

    override fun listByStatus(status: SourcingJobStatus): List<SourcingJob> =
        store.values.filter { it.status == status }.sortedBy { it.createdAt }

    override fun search(
        status: SourcingJobStatus?,
        provider: String?,
        pageable: Pageable,
    ): Page<SourcingJob> {
        val normProvider = provider?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val filtered = store.values
            .filter { status == null || it.status == status }
            .filter { normProvider == null || it.provider.uppercase() == normProvider }
            .sortedByDescending { it.id ?: 0L }
        return paginate(filtered, pageable)
    }

    private fun <T> paginate(items: List<T>, pageable: Pageable): Page<T> {
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(items.size)
        val to = (from + pageable.pageSize).coerceAtMost(items.size)
        return PageImpl(items.subList(from, to), pageable, items.size.toLong())
    }
}

@Repository
@Profile("!db")
class InMemorySourcingDraftRepository : SourcingDraftRepository {

    private val store = ConcurrentHashMap<Long, SourcingDraft>()
    private val seq = AtomicLong(1L)

    override fun save(entity: SourcingDraft): SourcingDraft {
        val id = entity.id ?: seq.getAndIncrement()
        entity.id = id
        entity.updatedAt = LocalDateTime.now()
        store[id] = entity
        return entity
    }

    override fun findById(id: Long): SourcingDraft? = store[id]

    override fun findAll(): List<SourcingDraft> = store.values.toList()

    override fun findAll(pageable: Pageable): Page<SourcingDraft> =
        paginate(store.values.sortedByDescending { it.id ?: 0L }, pageable)

    override fun deleteById(id: Long): Boolean = store.remove(id) != null

    override fun findByDraftCode(draftCode: String): SourcingDraft? {
        val norm = draftCode.trim()
        return store.values.firstOrNull { it.draftCode == norm }
    }

    override fun findBySourcePlatformAndSourceOfferId(sourcePlatform: String, sourceOfferId: String): SourcingDraft? {
        val normPlatform = sourcePlatform.trim().lowercase()
        val normOffer = sourceOfferId.trim()
        return store.values.firstOrNull {
            it.sourcePlatform.lowercase() == normPlatform && it.sourceOfferId == normOffer
        }
    }

    override fun search(
        draftStatus: SourcingDraftStatus?,
        keyword: String?,
        sourceOfferId: String?,
        jobCode: String?,
        pageable: Pageable,
    ): Page<SourcingDraft> {
        val normKw = keyword?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val normOffer = sourceOfferId?.trim()?.takeIf { it.isNotEmpty() }
        val normJob = jobCode?.trim()?.takeIf { it.isNotEmpty() }
        val filtered = store.values
            .filter { draftStatus == null || it.draftStatus == draftStatus }
            .filter { normOffer == null || it.sourceOfferId == normOffer }
            .filter { normJob == null || it.latestJobCode == normJob }
            .filter {
                normKw == null ||
                    it.title.lowercase().contains(normKw) ||
                    (it.titleTranslated?.lowercase()?.contains(normKw) == true) ||
                    it.sourceOfferId.lowercase().contains(normKw) ||
                    it.draftCode.lowercase().contains(normKw)
            }
            .sortedByDescending { it.updatedAt }
        return paginate(filtered, pageable)
    }

    private fun <T> paginate(items: List<T>, pageable: Pageable): Page<T> {
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(items.size)
        val to = (from + pageable.pageSize).coerceAtMost(items.size)
        return PageImpl(items.subList(from, to), pageable, items.size.toLong())
    }
}
