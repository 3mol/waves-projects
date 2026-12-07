package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.LogicalStockMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.util.Random

class LogicalInventoryAllocatorTest {

    private val allocator = LogicalInventoryAllocator()

    @Test
    fun `scenario 1 full allocation S equals 1 uses largest remainder method and avoids C=1 starvation`() {
        val participants = listOf(
            LogicalAllocationParticipant("SHOP-A", LogicalStockMode.SHARED_POOL, shareRatio = BigDecimal("0.5000")),
            LogicalAllocationParticipant("SHOP-B", LogicalStockMode.SHARED_POOL, shareRatio = BigDecimal("0.3000")),
            LogicalAllocationParticipant("SHOP-C", LogicalStockMode.SHARED_POOL, shareRatio = BigDecimal("0.2000")),
        )

        val res10 = allocator.allocate("GLOBAL", 10, participants)
        assertFalse(res10.ratioNormalized)
        assertEquals(10, res10.totalAllocated)
        assertEquals(0, res10.remainingPoolQty)
        assertEquals(5, res10.allocations.getValue("SHOP-A").allocatedQty)
        assertEquals(3, res10.allocations.getValue("SHOP-B").allocatedQty)
        assertEquals(2, res10.allocations.getValue("SHOP-C").allocatedQty)

        val res1 = allocator.allocate("GLOBAL", 1, participants)
        assertFalse(res1.ratioNormalized)
        assertEquals(1, res1.totalAllocated)
        assertEquals(0, res1.remainingPoolQty)
        assertEquals(1, res1.allocations.getValue("SHOP-A").allocatedQty)
        assertEquals(0, res1.allocations.getValue("SHOP-B").allocatedQty)
        assertEquals(0, res1.allocations.getValue("SHOP-C").allocatedQty)
    }

    @Test
    fun `scenario 2 under-allocated S less than 1 floors without distributing remainders`() {
        val participants = listOf(
            LogicalAllocationParticipant("SHOP-A", LogicalStockMode.SHARED_POOL, shareRatio = BigDecimal("0.4000")),
            LogicalAllocationParticipant("SHOP-B", LogicalStockMode.SHARED_POOL, shareRatio = BigDecimal("0.4000")),
        )

        val res10 = allocator.allocate("GLOBAL", 10, participants)
        assertFalse(res10.ratioNormalized)
        assertEquals(4, res10.allocations.getValue("SHOP-A").allocatedQty)
        assertEquals(4, res10.allocations.getValue("SHOP-B").allocatedQty)
        assertEquals(8, res10.totalAllocated)
        assertEquals(2, res10.remainingPoolQty)

        val res3 = allocator.allocate("GLOBAL", 3, participants)
        assertFalse(res3.ratioNormalized)
        assertEquals(1, res3.allocations.getValue("SHOP-A").allocatedQty)
        assertEquals(1, res3.allocations.getValue("SHOP-B").allocatedQty)
        assertEquals(2, res3.totalAllocated)
        assertEquals(1, res3.remainingPoolQty)
    }

    @Test
    fun `scenario 3 over-allocated S greater than 1 normalizes ratios and prevents oversell`() {
        val participants = listOf(
            LogicalAllocationParticipant("SHOP-A", LogicalStockMode.SHARED_POOL, shareRatio = BigDecimal("0.8000")),
            LogicalAllocationParticipant("SHOP-B", LogicalStockMode.SHARED_POOL, shareRatio = BigDecimal("0.8000")),
        )

        val res10 = allocator.allocate("GLOBAL", 10, participants)
        assertTrue(res10.ratioNormalized)
        assertEquals(5, res10.allocations.getValue("SHOP-A").allocatedQty)
        assertEquals(5, res10.allocations.getValue("SHOP-B").allocatedQty)
        assertTrue(res10.allocations.getValue("SHOP-A").ratioNormalized)
        assertEquals(10, res10.totalAllocated)
        assertEquals(0, res10.remainingPoolQty)

        // When centralQty is 0 and S > 1, flag ratioNormalized still surfaces
        val res0 = allocator.allocate("GLOBAL", 0, participants)
        assertTrue(res0.ratioNormalized)
        assertEquals(0, res0.allocations.getValue("SHOP-A").allocatedQty)
        assertEquals(0, res0.allocations.getValue("SHOP-B").allocatedQty)
    }

    @Test
    fun `scenario 4 exclusive priority competition then shared pool absorbs remainder`() {
        val participants = listOf(
            LogicalAllocationParticipant("SHOP-Y", LogicalStockMode.EXCLUSIVE, exclusiveQuota = 8, exclusivePriority = 20),
            LogicalAllocationParticipant("SHOP-X", LogicalStockMode.EXCLUSIVE, exclusiveQuota = 10, exclusivePriority = 10),
            LogicalAllocationParticipant("SHOP-Z", LogicalStockMode.SHARED_POOL, shareRatio = BigDecimal("1.0000")),
        )

        val res15 = allocator.allocate("REGION:NA", 15, participants)
        assertEquals(10, res15.allocations.getValue("SHOP-X").allocatedQty)
        assertEquals(5, res15.allocations.getValue("SHOP-Y").allocatedQty)
        assertEquals(0, res15.allocations.getValue("SHOP-Z").allocatedQty)
        assertEquals(15, res15.totalAllocated)

        val res25 = allocator.allocate("REGION:NA", 25, participants)
        assertEquals(10, res25.allocations.getValue("SHOP-X").allocatedQty)
        assertEquals(8, res25.allocations.getValue("SHOP-Y").allocatedQty)
        assertEquals(7, res25.allocations.getValue("SHOP-Z").allocatedQty)
        assertEquals(25, res25.totalAllocated)
    }

    @Test
    fun `tie breaking, disabled skipping, and negative central clamping work deterministically`() {
        val participants = listOf(
            LogicalAllocationParticipant("SHOP-B", LogicalStockMode.SHARED_POOL, shareRatio = BigDecimal("0.5000")),
            LogicalAllocationParticipant("SHOP-A", LogicalStockMode.SHARED_POOL, shareRatio = BigDecimal("0.5000")),
            LogicalAllocationParticipant("SHOP-D", LogicalStockMode.DISABLED),
            LogicalAllocationParticipant("SHOP-EB", LogicalStockMode.EXCLUSIVE, exclusiveQuota = 1, exclusivePriority = 10),
            LogicalAllocationParticipant("SHOP-EA", LogicalStockMode.EXCLUSIVE, exclusiveQuota = 1, exclusivePriority = 10),
        )

        val res = allocator.allocate("GLOBAL", 2, participants)
        // SHOP-EA wins priority=10 tie over SHOP-EB alphabetically
        assertEquals(1, res.allocations.getValue("SHOP-EA").allocatedQty)
        assertEquals(1, res.allocations.getValue("SHOP-EB").allocatedQty)
        assertEquals(0, res.allocations.getValue("SHOP-A").allocatedQty)
        assertFalse("SHOP-D" in res.allocations)

        // With 1 remaining after no exclusive, SHOP-A wins alphabetical tie for 0.5/0.5 remainder
        val tieRes = allocator.allocate("GLOBAL", 1, participants.filter { it.mode == LogicalStockMode.SHARED_POOL })
        assertEquals(1, tieRes.allocations.getValue("SHOP-A").allocatedQty)
        assertEquals(0, tieRes.allocations.getValue("SHOP-B").allocatedQty)

        // Negative central clamps to 0
        val negRes = allocator.allocate("GLOBAL", -5, participants)
        assertEquals(0, negRes.centralQty)
        assertEquals(0, negRes.totalAllocated)
    }

    @Test
    fun `randomized 500-iteration property test holds all 4 mathematical invariants`() {
        val random = Random(20261207L)
        val modes = listOf(LogicalStockMode.EXCLUSIVE, LogicalStockMode.SHARED_POOL, LogicalStockMode.DISABLED)

        repeat(500) { iter ->
            val centralQty = random.nextInt(300)
            val shopCount = 1 + random.nextInt(8)
            val participants = (1..shopCount).map { idx ->
                val mode = modes[random.nextInt(modes.size)]
                LogicalAllocationParticipant(
                    shopCode = "SHOP-$idx",
                    mode = mode,
                    exclusiveQuota = if (mode == LogicalStockMode.EXCLUSIVE) random.nextInt(80) else 0,
                    exclusivePriority = random.nextInt(5) * 10,
                    shareRatio = if (mode == LogicalStockMode.SHARED_POOL) {
                        BigDecimal.valueOf((1 + random.nextInt(100)).toLong(), 2)
                    } else {
                        BigDecimal.ZERO
                    },
                )
            }

            val forward = allocator.allocate("POOL-$iter", centralQty, participants)
            val reversed = allocator.allocate("POOL-$iter", centralQty, participants.shuffled(Random(iter.toLong())))

            // Invariant 1: non-negative
            assertTrue(forward.allocations.values.all { it.allocatedQty >= 0 }) {
                "Negative allocation on iter=$iter"
            }

            // Invariant 2: strict no-oversell
            assertTrue(forward.totalAllocated <= centralQty) {
                "Oversell on iter=$iter: ${forward.totalAllocated} > $centralQty"
            }
            assertEquals(centralQty - forward.totalAllocated, forward.remainingPoolQty)

            // Invariant 3: deterministic & input-order independent
            assertEquals(forward.allocations, reversed.allocations)

            // Invariant 4: full allocation (no dead stock) when S >= 1 and shared pool non-empty
            val sharedSum = participants
                .filter { it.mode == LogicalStockMode.SHARED_POOL && it.shareRatio > BigDecimal.ZERO }
                .fold(BigDecimal.ZERO) { acc, p -> acc.add(p.shareRatio) }
            if (sharedSum >= BigDecimal.ONE) {
                assertEquals(centralQty, forward.totalAllocated) {
                    "Dead stock left on iter=$iter when S=$sharedSum >= 1"
                }
            }
        }
    }
}
