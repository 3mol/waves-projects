package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.AccountingPeriodStatus
import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.repository.InMemoryCostAccountingPeriodRepository
import cc.miaooo.waves.inventory.repository.InMemoryCostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostAuditLogRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostPeriodSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostPriceSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryTransferInTransitCostRepository
import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDateTime

class CostAccountingPeriodServiceTest {

    @Test
    fun `enforces sequential period closing, freezes snapshots, logs audit, and rejects duplicate close`() {
        val periodRepo = InMemoryCostAccountingPeriodRepository()
        val periodSnapRepo = InMemoryInventoryCostPeriodSnapshotRepository()
        val snapRepo = InMemoryInventoryCostSnapshotRepository()
        val ledgerRepo = InMemoryInventoryCostLedgerRepository()
        val auditRepo = InMemoryInventoryCostAuditLogRepository()
        val auditService = InventoryCostAuditService(auditRepo, ObjectMapper())
        val lockRegistry = AggregateLockRegistry()
        val periodService = CostAccountingPeriodService(
            periodRepo, periodSnapRepo, snapRepo, ledgerRepo, auditService, lockRegistry,
        )
        val commandHandler = InventoryCostCommandHandler(
            ledgerRepo, snapRepo, InMemoryInventoryCostPriceSnapshotRepository(),
            InMemoryCostVarianceEntryRepository(), InMemoryTransferInTransitCostRepository(),
            auditService, lockRegistry,
        )

        commandHandler.recordInboundCost(
            warehouseCode = "WH-1",
            skuCode = "SKU-1",
            quantity = 10,
            entryType = CostLedgerEntryType.PURCHASE_INBOUND,
            sourceDocType = "INBOUND_ORDER",
            sourceDocCode = "IB-NOV",
            idempotencyKey = "IB-NOV",
            unitCostBase = BigDecimal("100.00"),
            occurredAt = LocalDateTime.of(2026, 11, 15, 10, 0),
        )

        // 跳过未关账的 2026-11 直接关 2026-12 -> 5050
        val skipEx = assertThrows(BusinessException::class.java) {
            periodService.closePeriod("2026-12")
        }
        assertThat(skipEx.code).isEqualTo(BusinessException.COST_PERIOD_PREVIOUS_OPEN)

        // 无效期间格式 -> 5047
        val badKeyEx = assertThrows(BusinessException::class.java) {
            periodService.closePeriod("2026/11")
        }
        assertThat(badKeyEx.code).isEqualTo(BusinessException.COST_ADJUSTMENT_INVALID)

        // 先关 2026-11
        val nov = periodService.closePeriod("2026-11")
        assertThat(nov.status).isEqualTo(AccountingPeriodStatus.CLOSED)
        assertThat(nov.snapshotCount).isEqualTo(1)
        assertThat(nov.totalInventoryValueBase).isEqualByComparingTo("1000.0000")
        assertThat(periodSnapRepo.findByPeriodKey("2026-11")).hasSize(1)
        assertThat(auditService.verifyChain("ALL", "PERIOD:2026-11").valid).isTrue()

        // 重复关账 -> 5049
        val dupEx = assertThrows(BusinessException::class.java) {
            periodService.closePeriod("2026-11")
        }
        assertThat(dupEx.code).isEqualTo(BusinessException.COST_PERIOD_CLOSED)

        // 之后可顺序关 2026-12
        val dec = periodService.closePeriod("2026-12")
        assertThat(dec.status).isEqualTo(AccountingPeriodStatus.CLOSED)
        assertThat(periodService.listPeriods().map { it.periodKey }).containsExactly("2026-12", "2026-11")
    }
}
