package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.inventory.entity.RecalcQueueStatus
import cc.miaooo.waves.inventory.entity.SellableRecalcQueueEntry
import cc.miaooo.waves.inventory.repository.jpa.JdbcSellableRecalcQueueRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.RowMapper
import java.sql.Timestamp
import java.time.LocalDateTime

class SellableRecalcQueueTest {

    @Test
    fun `InMemory queue coalesces within maxWaitMs, resets after DONE, and guards version on complete`() {
        val repo = InMemorySellableRecalcQueueRepository()
        val t0 = LocalDateTime.of(2026, 12, 7, 10, 0, 0)

        // Initial enqueue
        val e1 = repo.enqueue("SKU-1", ChannelRecalcTriggerReason.INVENTORY_CHANGED, "IB-1", false, 2000L, 10000L, t0)
        assertEquals(RecalcQueueStatus.PENDING, e1.status)
        assertEquals(1L, e1.version)
        assertEquals(t0.plusSeconds(2), e1.dueAt)
        assertEquals(1L, repo.countPending())

        // Second event 1s later extends dueAt to t0 + 3s, preserving earliestAt and bumping version
        val e2 = repo.enqueue("SKU-1", ChannelRecalcTriggerReason.GOODS_CHANGED, "G-1", false, 2000L, 10000L, t0.plusSeconds(1))
        assertEquals(t0, e2.earliestAt)
        assertEquals(t0.plusSeconds(3), e2.dueAt)
        assertEquals(2L, e2.version)

        // Burst event at t0 + 9s clamps dueAt at earliestAt + maxWaitMs (t0 + 10s), not t0 + 11s
        val e3 = repo.enqueue("SKU-1", ChannelRecalcTriggerReason.SKU_RULE_CHANGED, "R-1", true, 2000L, 10000L, t0.plusSeconds(9))
        assertEquals(t0.plusSeconds(10), e3.dueAt)
        assertTrue(e3.forceReport)
        assertEquals(3L, e3.version)

        // Not due yet at t0 + 9s
        assertTrue(repo.findDueEntries(t0.plusSeconds(9), 10).isEmpty())
        // Due at t0 + 10s
        assertEquals(1, repo.findDueEntries(t0.plusSeconds(10), 10).size)

        // Concurrent version mismatch prevents marking DONE
        assertFalse(repo.completeIfVersionMatches("SKU-1", 2L, t0.plusSeconds(10)))
        assertEquals(RecalcQueueStatus.PENDING, repo.findBySkuCode("SKU-1")!!.status)

        // Matching version marks DONE and clears forceReport
        val locked = repo.lockForUpdateSkipLocked("SKU-1")
        assertNotNull(locked)
        assertTrue(repo.completeIfVersionMatches("SKU-1", 3L, t0.plusSeconds(10)))
        assertEquals(RecalcQueueStatus.DONE, repo.findBySkuCode("SKU-1")!!.status)
        assertFalse(repo.findBySkuCode("SKU-1")!!.forceReport)
        assertEquals(0L, repo.countPending())
        assertNull(repo.lockForUpdateSkipLocked("SKU-1"))

        // Enqueue after DONE starts fresh earliestAt window and resets forceReport
        val tNext = t0.plusMinutes(5)
        val e4 = repo.enqueue("SKU-1", ChannelRecalcTriggerReason.INVENTORY_CHANGED, "IB-2", false, 2000L, 10000L, tNext)
        assertEquals(RecalcQueueStatus.PENDING, e4.status)
        assertEquals(tNext, e4.earliestAt)
        assertEquals(tNext.plusSeconds(2), e4.dueAt)
        assertFalse(e4.forceReport)
        assertEquals(4L, e4.version)
    }

    @Test
    fun `JdbcSellableRecalcQueueRepository delegates SQL operations cleanly`() {
        val jdbcTemplate = Mockito.mock(JdbcTemplate::class.java)
        val repo = JdbcSellableRecalcQueueRepository(jdbcTemplate)
        val now = LocalDateTime.of(2026, 12, 7, 10, 0, 0)
        val expected = SellableRecalcQueueEntry().apply {
            skuCode = "SKU-1"
            status = RecalcQueueStatus.PENDING
            reason = ChannelRecalcTriggerReason.INVENTORY_CHANGED
            referenceCode = "IB-1"
            forceReport = false
            earliestAt = now
            dueAt = now.plusSeconds(2)
            version = 1L
            createdAt = now
            updatedAt = now
        }

        Mockito.`when`(
            jdbcTemplate.query(
                Mockito.anyString(),
                Mockito.any<RowMapper<SellableRecalcQueueEntry>>(),
                Mockito.any(),
                Mockito.any(),
                Mockito.any(),
                Mockito.any(),
                Mockito.any(),
                Mockito.any(),
                Mockito.any(),
                Mockito.any(),
                Mockito.any(),
            ),
        ).thenReturn(listOf(expected))

        val enqueued = repo.enqueue("SKU-1", ChannelRecalcTriggerReason.INVENTORY_CHANGED, "IB-1", false, 2000L, 10000L, now)
        assertEquals("SKU-1", enqueued.skuCode)

        Mockito.`when`(
            jdbcTemplate.query(
                Mockito.anyString(),
                Mockito.any<RowMapper<SellableRecalcQueueEntry>>(),
                Mockito.anyString(),
            ),
        ).thenReturn(listOf(expected))
        assertEquals("SKU-1", repo.findBySkuCode("SKU-1")?.skuCode)
        assertEquals("SKU-1", repo.lockForUpdateSkipLocked("SKU-1")?.skuCode)

        Mockito.`when`(
            jdbcTemplate.query(
                Mockito.anyString(),
                Mockito.any<RowMapper<SellableRecalcQueueEntry>>(),
                Mockito.any(Timestamp::class.java),
                Mockito.anyInt(),
            ),
        ).thenReturn(listOf(expected))
        assertEquals(1, repo.findDueEntries(now.plusSeconds(3), 50).size)

        Mockito.`when`(
            jdbcTemplate.update(
                Mockito.anyString(),
                Mockito.any(Timestamp::class.java),
                Mockito.eq("SKU-1"),
                Mockito.eq(1L),
            ),
        ).thenReturn(1)
        assertTrue(repo.completeIfVersionMatches("SKU-1", 1L, now))

        Mockito.`when`(jdbcTemplate.queryForObject(Mockito.anyString(), Mockito.eq(Long::class.java))).thenReturn(2L)
        assertEquals(2L, repo.countPending())

        assertEquals("ok", repo.withSkuLock("SKU-1") { "ok" })
    }
}
