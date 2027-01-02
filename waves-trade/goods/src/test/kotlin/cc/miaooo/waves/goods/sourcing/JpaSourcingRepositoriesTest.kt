package cc.miaooo.waves.goods.sourcing

import cc.miaooo.waves.goods.sourcing.entity.SourcingDraft
import cc.miaooo.waves.goods.sourcing.entity.SourcingDraftStatus
import cc.miaooo.waves.goods.sourcing.entity.SourcingJob
import cc.miaooo.waves.goods.sourcing.entity.SourcingJobStatus
import cc.miaooo.waves.goods.sourcing.repository.jpa.JpaSourcingDraftInner
import cc.miaooo.waves.goods.sourcing.repository.jpa.JpaSourcingDraftRepositoryAdapter
import cc.miaooo.waves.goods.sourcing.repository.jpa.JpaSourcingJobInner
import cc.miaooo.waves.goods.sourcing.repository.jpa.JpaSourcingJobRepositoryAdapter
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.jpa.repository.Query
import java.util.Optional

class JpaSourcingRepositoriesTest {

    @Test
    fun `search queries use empty string sentinel instead of nullable string checks`() {
        val jobSearchMethod = JpaSourcingJobInner::class.java.getMethod(
            "search",
            SourcingJobStatus::class.java,
            String::class.java,
            org.springframework.data.domain.Pageable::class.java,
        )
        val jobQuery = jobSearchMethod.getAnnotation(Query::class.java).value
        assertThat(jobQuery)
            .contains(":provider = ''")
            .doesNotContain(":provider IS NULL")

        val draftSearchMethod = JpaSourcingDraftInner::class.java.getMethod(
            "search",
            SourcingDraftStatus::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            org.springframework.data.domain.Pageable::class.java,
        )
        val draftQuery = draftSearchMethod.getAnnotation(Query::class.java).value
        assertThat(draftQuery)
            .contains(":keyword = ''")
            .contains(":sourceOfferId = ''")
            .contains(":jobCode = ''")
            .contains("LIKE LOWER(CONCAT('%', :keyword, '%'))")
            .doesNotContain(":keyword IS NULL")
            .doesNotContain(":sourceOfferId IS NULL")
            .doesNotContain(":jobCode IS NULL")
    }

    @Test
    fun `job repository adapter normalizes search params and delegates CRUD operations`() {
        val inner = mock(JpaSourcingJobInner::class.java)
        val adapter = JpaSourcingJobRepositoryAdapter(inner)
        val pageable = PageRequest.of(0, 10)
        val job = SourcingJob().apply {
            jobCode = "JOB-001"
            provider = "APIFY"
        }
        val page = PageImpl(listOf(job), pageable, 1L)

        `when`(inner.save(job)).thenReturn(job)
        `when`(inner.findById(1L)).thenReturn(Optional.of(job))
        `when`(inner.findById(2L)).thenReturn(Optional.empty())
        `when`(inner.findAll()).thenReturn(listOf(job))
        `when`(inner.findAll(pageable)).thenReturn(page)
        `when`(inner.existsById(1L)).thenReturn(true)
        `when`(inner.existsById(2L)).thenReturn(false)
        `when`(inner.findByJobCode("JOB-001")).thenReturn(job)
        `when`(inner.findByStatusOrderByCreatedAtAsc(SourcingJobStatus.RUNNING)).thenReturn(listOf(job))
        `when`(inner.search(null, "", pageable)).thenReturn(page)
        `when`(inner.search(SourcingJobStatus.SUCCEEDED, "APIFY", pageable)).thenReturn(page)

        assertThat(adapter.save(job)).isSameAs(job)
        assertThat(adapter.findById(1L)).isSameAs(job)
        assertThat(adapter.findById(2L)).isNull()
        assertThat(adapter.findAll()).containsExactly(job)
        assertThat(adapter.findAll(pageable).content).containsExactly(job)
        assertThat(adapter.deleteById(1L)).isTrue()
        assertThat(adapter.deleteById(2L)).isFalse()
        assertThat(adapter.findByJobCode("  JOB-001  ")).isSameAs(job)
        assertThat(adapter.listByStatus(SourcingJobStatus.RUNNING)).containsExactly(job)

        adapter.search(null, null, pageable)
        adapter.search(null, "", pageable)
        adapter.search(null, "   ", pageable)
        adapter.search(SourcingJobStatus.SUCCEEDED, "  apify  ", pageable)

        verify(inner).deleteById(1L)
        verify(inner, never()).deleteById(2L)
        verify(inner, times(3)).search(null, "", pageable)
        verify(inner).search(SourcingJobStatus.SUCCEEDED, "APIFY", pageable)
    }

    @Test
    fun `draft repository adapter normalizes search params and delegates CRUD operations`() {
        val inner = mock(JpaSourcingDraftInner::class.java)
        val adapter = JpaSourcingDraftRepositoryAdapter(inner)
        val pageable = PageRequest.of(0, 10)
        val draft = SourcingDraft().apply {
            draftCode = "DRF-001"
            sourcePlatform = "1688"
            sourceOfferId = "1016049101328"
        }
        val page = PageImpl(listOf(draft), pageable, 1L)

        `when`(inner.save(draft)).thenReturn(draft)
        `when`(inner.findById(1L)).thenReturn(Optional.of(draft))
        `when`(inner.findById(2L)).thenReturn(Optional.empty())
        `when`(inner.findAll()).thenReturn(listOf(draft))
        `when`(inner.findAll(pageable)).thenReturn(page)
        `when`(inner.existsById(1L)).thenReturn(true)
        `when`(inner.existsById(2L)).thenReturn(false)
        `when`(inner.findByDraftCode("DRF-001")).thenReturn(draft)
        `when`(inner.findBySourcePlatformAndSourceOfferId("1688", "1016049101328")).thenReturn(draft)
        `when`(inner.search(null, "", "", "", pageable)).thenReturn(page)
        `when`(inner.search(SourcingDraftStatus.DRAFT, "pizza", "1016049101328", "JOB-001", pageable)).thenReturn(page)

        assertThat(adapter.save(draft)).isSameAs(draft)
        assertThat(adapter.findById(1L)).isSameAs(draft)
        assertThat(adapter.findById(2L)).isNull()
        assertThat(adapter.findAll()).containsExactly(draft)
        assertThat(adapter.findAll(pageable).content).containsExactly(draft)
        assertThat(adapter.deleteById(1L)).isTrue()
        assertThat(adapter.deleteById(2L)).isFalse()
        assertThat(adapter.findByDraftCode("  DRF-001  ")).isSameAs(draft)
        assertThat(adapter.findBySourcePlatformAndSourceOfferId(" 1688 ", " 1016049101328 ")).isSameAs(draft)

        adapter.search(null, null, null, null, pageable)
        adapter.search(null, "", "", "", pageable)
        adapter.search(null, "   ", "  ", "  ", pageable)
        adapter.search(SourcingDraftStatus.DRAFT, "  PiZZa  ", " 1016049101328 ", " JOB-001 ", pageable)

        verify(inner).deleteById(1L)
        verify(inner, never()).deleteById(2L)
        verify(inner, times(3)).search(null, "", "", "", pageable)
        verify(inner).search(SourcingDraftStatus.DRAFT, "pizza", "1016049101328", "JOB-001", pageable)
    }
}
