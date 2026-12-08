package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.LogicalStockMode
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.math.RoundingMode

data class LogicalAllocationParticipant(
    val shopCode: String,
    val mode: LogicalStockMode,
    val exclusiveQuota: Int = 0,
    val exclusivePriority: Int = 100,
    val shareRatio: BigDecimal = BigDecimal.ZERO,
)

data class LogicalShopAllocation(
    val shopCode: String,
    val mode: LogicalStockMode,
    val allocatedQty: Int,
    val ratioNormalized: Boolean,
)

data class LogicalAllocationResult(
    val scopeKey: String,
    val centralQty: Int,
    val allocations: Map<String, LogicalShopAllocation>,
    val ratioNormalized: Boolean,
    val totalAllocated: Int,
    val remainingPoolQty: Int,
)

@Component
class LogicalInventoryAllocator {

    private data class SharedCandidate(
        val shopCode: String,
        val shareRatio: BigDecimal,
        val baseQty: Int,
        val remainderNumerator: BigDecimal,
    )

    fun allocate(
        scopeKey: String,
        centralQty: Int,
        participants: List<LogicalAllocationParticipant>,
    ): LogicalAllocationResult {
        val safeCentral = maxOf(0, centralQty)
        var remaining = safeCentral
        val resultMap = linkedMapOf<String, LogicalShopAllocation>()

        // Step 1: EXCLUSIVE 按 (exclusivePriority ASC, shopCode ASC) 依次抢占独占配额
        val exclusiveParticipants = participants
            .filter { it.mode == LogicalStockMode.EXCLUSIVE }
            .sortedWith(compareBy({ it.exclusivePriority }, { it.shopCode }))
        for (p in exclusiveParticipants) {
            val quota = maxOf(0, p.exclusiveQuota)
            val allocated = minOf(quota, remaining)
            remaining -= allocated
            resultMap[p.shopCode] = LogicalShopAllocation(
                shopCode = p.shopCode,
                mode = LogicalStockMode.EXCLUSIVE,
                allocatedQty = allocated,
                ratioNormalized = false,
            )
        }

        // Step 2: SHARED_POOL 按比例分配剩余可用量
        val sharedParticipants = participants
            .filter { it.mode == LogicalStockMode.SHARED_POOL && it.shareRatio > BigDecimal.ZERO }
            .sortedBy { it.shopCode }

        val sumRatio = sharedParticipants.fold(BigDecimal.ZERO) { acc, p -> acc.add(p.shareRatio) }
        val ratioNormalized = sumRatio > BigDecimal.ONE

        if (sharedParticipants.isNotEmpty()) {
            if (remaining == 0) {
                for (p in sharedParticipants) {
                    resultMap[p.shopCode] = LogicalShopAllocation(
                        shopCode = p.shopCode,
                        mode = LogicalStockMode.SHARED_POOL,
                        allocatedQty = 0,
                        ratioNormalized = ratioNormalized,
                    )
                }
            } else if (sumRatio < BigDecimal.ONE) {
                // 未满额分配（S < 1）：向下取整，严格保留 (1 - S) 公共缓冲余量
                val remainingBd = BigDecimal.valueOf(remaining.toLong())
                for (p in sharedParticipants) {
                    val allocated = remainingBd.multiply(p.shareRatio)
                        .setScale(0, RoundingMode.FLOOR)
                        .intValueExact()
                    resultMap[p.shopCode] = LogicalShopAllocation(
                        shopCode = p.shopCode,
                        mode = LogicalStockMode.SHARED_POOL,
                        allocatedQty = allocated,
                        ratioNormalized = false,
                    )
                }
            } else {
                // 满额 (S == 1) 或超限归一化 (S > 1)：精确 divideAndRemainder + 最大余数法（Hamilton）
                val remainingBd = BigDecimal.valueOf(remaining.toLong())
                val candidates = sharedParticipants.map { p ->
                    val numerator = remainingBd.multiply(p.shareRatio)
                    val divRem = numerator.divideAndRemainder(sumRatio)
                    SharedCandidate(
                        shopCode = p.shopCode,
                        shareRatio = p.shareRatio,
                        baseQty = divRem[0].intValueExact(),
                        remainderNumerator = divRem[1],
                    )
                }
                val baseSum = candidates.sumOf { it.baseQty }
                val remCount = remaining - baseSum
                val bonusShops = candidates
                    .sortedWith(
                        compareByDescending<SharedCandidate> { it.remainderNumerator }
                            .thenByDescending { it.shareRatio }
                            .thenBy { it.shopCode },
                    )
                    .take(remCount)
                    .map { it.shopCode }
                    .toSet()

                for (c in candidates) {
                    val qty = c.baseQty + if (c.shopCode in bonusShops) 1 else 0
                    resultMap[c.shopCode] = LogicalShopAllocation(
                        shopCode = c.shopCode,
                        mode = LogicalStockMode.SHARED_POOL,
                        allocatedQty = qty,
                        ratioNormalized = ratioNormalized,
                    )
                }
            }
        }

        // Step 3: DISABLED 模式跳过，不占池配额
        val totalAllocated = resultMap.values.sumOf { it.allocatedQty }
        return LogicalAllocationResult(
            scopeKey = scopeKey,
            centralQty = safeCentral,
            allocations = resultMap,
            ratioNormalized = ratioNormalized,
            totalAllocated = totalAllocated,
            remainingPoolQty = safeCentral - totalAllocated,
        )
    }
}
