package cc.miaooo.waves.common.repository

import cc.miaooo.waves.common.entity.BaseEntity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/**
 * InMemoryRepository 单测（#26）：id 分配、双 profile 统一的时间戳语义接线，
 * 以及并发 save 下「id 唯一 + 不丢实体」的存储契约（in-memory profile 的全部并发保障）。
 */
class InMemoryRepositoryTest {

    private class DemoEntity(var name: String = "") : BaseEntity()

    private class DemoInMemoryRepository : InMemoryRepository<DemoEntity>()

    @Test
    fun `first save assigns id and stamps both timestamps`() {
        val repo = DemoInMemoryRepository()
        val entity = DemoEntity("a")
        val stale = LocalDateTime.now().minusHours(1)
        entity.createdAt = stale
        entity.updatedAt = stale

        repo.save(entity)

        assertThat(entity.id).isEqualTo(1L)
        // prePersist 在首次落库时显式调用（与 db profile 的 JPA 回调同一语义）
        assertThat(entity.createdAt).isAfter(stale)
        assertThat(entity.updatedAt).isAfter(stale)
        assertThat(repo.findById(1L)).isSameAs(entity)
    }

    @Test
    fun `re-save keeps id and advances only updatedAt`() {
        val repo = DemoInMemoryRepository()
        val entity = DemoEntity("a")
        repo.save(entity)
        val idAfterFirstSave = entity.id
        val createdAtAfterFirstSave = entity.createdAt
        entity.updatedAt = LocalDateTime.now().minusHours(1)

        repo.save(entity)

        assertThat(entity.id).isEqualTo(idAfterFirstSave)
        assertThat(entity.createdAt).isEqualTo(createdAtAfterFirstSave)
        assertThat(entity.updatedAt).isAfter(LocalDateTime.now().minusHours(1))
        assertThat(repo.findAll()).hasSize(1)
    }

    @Test
    fun `concurrent saves assign unique ids and keep every entity`() {
        val repo = DemoInMemoryRepository()
        val threads = 8
        val savesPerThread = 50
        val startGate = CountDownLatch(1)
        val seenIds = ConcurrentHashMap<Long, Boolean>()
        val pool = Executors.newFixedThreadPool(threads)
        repeat(threads) { t ->
            pool.submit {
                startGate.await()
                repeat(savesPerThread) { i ->
                    val saved = repo.save(DemoEntity("t$t-$i"))
                    check(seenIds.putIfAbsent(saved.id!!, true) == null) { "duplicate id: ${saved.id}" }
                }
            }
        }

        startGate.countDown()
        pool.shutdown()
        assertThat(pool.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS)).isTrue()

        val all = repo.findAll()
        assertThat(all).hasSize(threads * savesPerThread)
        assertThat(all.map { it.id }.toSet()).hasSize(threads * savesPerThread)
        // id 从 1 开始连续分配，无空洞
        assertThat(all.map { it.id!! }.sorted())
            .containsExactlyElementsOf((1L..(threads * savesPerThread).toLong()).toList())
    }

    @Test
    fun `findById and deleteById round-trip`() {
        val repo = DemoInMemoryRepository()
        val first = repo.save(DemoEntity("a"))
        val second = repo.save(DemoEntity("b"))

        assertThat(repo.findById(first.id!!)).isSameAs(first)
        assertThat(repo.deleteById(first.id!!)).isTrue()
        assertThat(repo.findById(first.id!!)).isNull()
        assertThat(repo.deleteById(first.id!!)).isFalse()
        assertThat(repo.findAll().map { it.name }).containsExactly("b")
        assertThat(second.id).isEqualTo(2L)
    }
}
