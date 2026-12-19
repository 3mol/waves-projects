package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.common.enum.AccountingPeriodStatus
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.inventory.entity.CostAccountingPeriod
import cc.miaooo.waves.inventory.entity.CostVarianceEntry
import cc.miaooo.waves.inventory.entity.InventoryCostAdjustment
import cc.miaooo.waves.inventory.entity.InventoryCostAuditLog
import cc.miaooo.waves.inventory.entity.InventoryCostLedger
import cc.miaooo.waves.inventory.entity.InventoryCostPeriodSnapshot
import cc.miaooo.waves.inventory.entity.InventoryCostPriceSnapshot
import cc.miaooo.waves.inventory.entity.InventoryCostSnapshot
import cc.miaooo.waves.inventory.entity.TransferInTransitCost
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import cc.miaooo.waves.inventory.repository.InMemoryCostAccountingPeriodRepository
import cc.miaooo.waves.inventory.repository.InMemoryCostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostAdjustmentRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostAuditLogRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostPeriodSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostPriceSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryInventoryCostSnapshotRepository
import cc.miaooo.waves.inventory.repository.InMemoryTransferInTransitCostRepository
import java.time.LocalDateTime
import jakarta.persistence.LockModeType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import java.util.Optional

@ExtendWith(MockitoExtension::class)
class JpaInventoryCostRepositoryAdapterTest {

    @Mock private lateinit var ledgerInner: JpaInventoryCostLedgerRepositoryInner
    @Mock private lateinit var snapshotInner: JpaInventoryCostSnapshotRepositoryInner
    @Mock private lateinit var priceSnapshotInner: JpaInventoryCostPriceSnapshotRepositoryInner
    @Mock private lateinit var varianceInner: JpaCostVarianceEntryRepositoryInner
    @Mock private lateinit var transitInner: JpaTransferInTransitCostRepositoryInner
    @Mock private lateinit var auditInner: JpaInventoryCostAuditLogRepositoryInner
    @Mock private lateinit var adjustmentInner: JpaInventoryCostAdjustmentRepositoryInner
    @Mock private lateinit var periodInner: JpaCostAccountingPeriodRepositoryInner
    @Mock private lateinit var periodSnapshotInner: JpaInventoryCostPeriodSnapshotRepositoryInner

    private val pageable = PageRequest.of(0, 10)

    @Test
    fun `findByWarehouseCodeAndSkuCodeForUpdate is guarded by PESSIMISTIC_WRITE lock`() {
        val method = JpaInventoryCostSnapshotRepositoryInner::class.java
            .getMethod("findByWarehouseCodeAndSkuCodeForUpdate", String::class.java, String::class.java)
        val lock = method.getAnnotation(org.springframework.data.jpa.repository.Lock::class.java)
        assertThat(lock).isNotNull
        assertThat(lock!!.value).isEqualTo(LockModeType.PESSIMISTIC_WRITE)
    }

    @Test
    fun `all six JPA adapters delegate CRUD and normalized search queries`() {
        val ledger = InventoryCostLedger().apply { id = 1L; ledgerCode = "CL-1"; idempotencyKey = "IDEM-1" }
        val ledgerAdapter = JpaInventoryCostLedgerRepositoryAdapter(ledgerInner)
        `when`(ledgerInner.save(ledger)).thenReturn(ledger)
        `when`(ledgerInner.findById(1L)).thenReturn(Optional.of(ledger))
        `when`(ledgerInner.findAll()).thenReturn(listOf(ledger))
        `when`(ledgerInner.findAll(pageable)).thenReturn(PageImpl(listOf(ledger), pageable, 1))
        `when`(ledgerInner.existsById(1L)).thenReturn(true)
        `when`(ledgerInner.findByIdempotencyKey("IDEM-1")).thenReturn(ledger)
        `when`(ledgerInner.findByLedgerCode("CL-1")).thenReturn(ledger)
        `when`(ledgerInner.findByWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc("WH-1", "SKU-1")).thenReturn(listOf(ledger))
        `when`(ledgerInner.search("WH-1", null, "2026-12", null, pageable)).thenReturn(PageImpl(listOf(ledger), pageable, 1))
        assertThat(ledgerAdapter.save(ledger)).isSameAs(ledger)
        assertThat(ledgerAdapter.findById(1L)).isSameAs(ledger)
        assertThat(ledgerAdapter.findAll()).containsExactly(ledger)
        assertThat(ledgerAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(ledgerAdapter.deleteById(1L)).isTrue()
        assertThat(ledgerAdapter.findByIdempotencyKey("IDEM-1")).isSameAs(ledger)
        assertThat(ledgerAdapter.findByLedgerCode("CL-1")).isSameAs(ledger)
        assertThat(ledgerAdapter.findByWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc("WH-1", "SKU-1")).containsExactly(ledger)
        assertThat(ledgerAdapter.search(" WH-1 ", " ", "2026-12", "", pageable).totalElements).isEqualTo(1)
        verify(ledgerInner).deleteById(1L)

        val snap = InventoryCostSnapshot().apply { id = 2L; warehouseCode = "WH-1"; skuCode = "SKU-1" }
        val snapAdapter = JpaInventoryCostSnapshotRepositoryAdapter(snapshotInner)
        `when`(snapshotInner.save(snap)).thenReturn(snap)
        `when`(snapshotInner.findById(2L)).thenReturn(Optional.of(snap))
        `when`(snapshotInner.findAll()).thenReturn(listOf(snap))
        `when`(snapshotInner.findAll(pageable)).thenReturn(PageImpl(listOf(snap), pageable, 1))
        `when`(snapshotInner.existsById(2L)).thenReturn(false)
        `when`(snapshotInner.findByWarehouseCodeAndSkuCode("WH-1", "SKU-1")).thenReturn(snap)
        `when`(snapshotInner.findByWarehouseCodeAndSkuCodeForUpdate("WH-1", "SKU-1")).thenReturn(snap)
        `when`(snapshotInner.search("WH-1", "SKU-1", pageable)).thenReturn(PageImpl(listOf(snap), pageable, 1))
        assertThat(snapAdapter.save(snap)).isSameAs(snap)
        assertThat(snapAdapter.findById(2L)).isSameAs(snap)
        assertThat(snapAdapter.findAll()).containsExactly(snap)
        assertThat(snapAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(snapAdapter.deleteById(2L)).isFalse()
        assertThat(snapAdapter.findByWarehouseCodeAndSkuCode("WH-1", "SKU-1")).isSameAs(snap)
        assertThat(snapAdapter.findByWarehouseCodeAndSkuCodeForUpdate("WH-1", "SKU-1")).isSameAs(snap)
        assertThat(snapAdapter.search("WH-1", "SKU-1", pageable).totalElements).isEqualTo(1)

        val priceSnap = InventoryCostPriceSnapshot().apply { id = 3L; warehouseCode = "WH-1"; skuCode = "SKU-1" }
        val priceAdapter = JpaInventoryCostPriceSnapshotRepositoryAdapter(priceSnapshotInner)
        `when`(priceSnapshotInner.save(priceSnap)).thenReturn(priceSnap)
        `when`(priceSnapshotInner.findById(3L)).thenReturn(Optional.of(priceSnap))
        `when`(priceSnapshotInner.findAll()).thenReturn(listOf(priceSnap))
        `when`(priceSnapshotInner.findAll(pageable)).thenReturn(PageImpl(listOf(priceSnap), pageable, 1))
        `when`(priceSnapshotInner.existsById(3L)).thenReturn(true)
        `when`(priceSnapshotInner.search("WH-1", null, 1L, true, pageable)).thenReturn(PageImpl(listOf(priceSnap), pageable, 1))
        `when`(priceSnapshotInner.findByWarehouseCodeAndSkuCodeAndIsActiveTrueOrderBySnapshotVersionAsc("WH-1", "SKU-1")).thenReturn(listOf(priceSnap))
        assertThat(priceAdapter.save(priceSnap)).isSameAs(priceSnap)
        assertThat(priceAdapter.findById(3L)).isSameAs(priceSnap)
        assertThat(priceAdapter.findAll()).containsExactly(priceSnap)
        assertThat(priceAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(priceAdapter.deleteById(3L)).isTrue()
        assertThat(priceAdapter.search("WH-1", "", 1L, true, pageable).totalElements).isEqualTo(1)
        assertThat(priceAdapter.listActiveByWarehouseAndSku("WH-1", "SKU-1")).containsExactly(priceSnap)

        val variance = CostVarianceEntry().apply { id = 4L; warehouseCode = "WH-1"; skuCode = "SKU-1" }
        val varianceAdapter = JpaCostVarianceEntryRepositoryAdapter(varianceInner)
        `when`(varianceInner.save(variance)).thenReturn(variance)
        `when`(varianceInner.findById(4L)).thenReturn(Optional.of(variance))
        `when`(varianceInner.findAll()).thenReturn(listOf(variance))
        `when`(varianceInner.findAll(pageable)).thenReturn(PageImpl(listOf(variance), pageable, 1))
        `when`(varianceInner.existsById(4L)).thenReturn(false)
        `when`(varianceInner.search("WH-1", null, "2026-12", CostVarianceType.MISSING_COST_BASIS, pageable))
            .thenReturn(PageImpl(listOf(variance), pageable, 1))
        assertThat(varianceAdapter.save(variance)).isSameAs(variance)
        assertThat(varianceAdapter.findById(4L)).isSameAs(variance)
        assertThat(varianceAdapter.findAll()).containsExactly(variance)
        assertThat(varianceAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(varianceAdapter.deleteById(4L)).isFalse()
        assertThat(varianceAdapter.search("WH-1", null, "2026-12", CostVarianceType.MISSING_COST_BASIS, pageable).totalElements).isEqualTo(1)

        val transit = TransferInTransitCost().apply { id = 5L; shipmentCode = "MPS-1"; skuCode = "SKU-1" }
        val transitAdapter = JpaTransferInTransitCostRepositoryAdapter(transitInner)
        `when`(transitInner.save(transit)).thenReturn(transit)
        `when`(transitInner.findById(5L)).thenReturn(Optional.of(transit))
        `when`(transitInner.findAll()).thenReturn(listOf(transit))
        `when`(transitInner.findAll(pageable)).thenReturn(PageImpl(listOf(transit), pageable, 1))
        `when`(transitInner.existsById(5L)).thenReturn(true)
        `when`(transitInner.findByShipmentCodeAndSkuCode("MPS-1", "SKU-1")).thenReturn(transit)
        `when`(transitInner.findByShipmentCodeOrderBySkuCodeAsc("MPS-1")).thenReturn(listOf(transit))
        `when`(transitInner.findByTransferOrderCodeAndStatusOrderByShipmentCodeAscSkuCodeAsc("TO-1", TransferTransitCostStatus.IN_TRANSIT))
            .thenReturn(listOf(transit))
        `when`(transitInner.search("MPS-1", null, "WH-2", TransferTransitCostStatus.IN_TRANSIT, pageable))
            .thenReturn(PageImpl(listOf(transit), pageable, 1))
        assertThat(transitAdapter.save(transit)).isSameAs(transit)
        assertThat(transitAdapter.findById(5L)).isSameAs(transit)
        assertThat(transitAdapter.findAll()).containsExactly(transit)
        assertThat(transitAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(transitAdapter.deleteById(5L)).isTrue()
        assertThat(transitAdapter.findByShipmentCodeAndSkuCode("MPS-1", "SKU-1")).isSameAs(transit)
        assertThat(transitAdapter.findByShipmentCode("MPS-1")).containsExactly(transit)
        assertThat(transitAdapter.findByTransferOrderCodeAndStatus("TO-1", TransferTransitCostStatus.IN_TRANSIT)).containsExactly(transit)
        assertThat(transitAdapter.search("MPS-1", "", "WH-2", TransferTransitCostStatus.IN_TRANSIT, pageable).totalElements).isEqualTo(1)

        val audit = InventoryCostAuditLog().apply { id = 6L; auditCode = "AUD-1"; warehouseCode = "WH-1"; skuCode = "SKU-1" }
        val auditAdapter = JpaInventoryCostAuditLogRepositoryAdapter(auditInner)
        `when`(auditInner.save(audit)).thenReturn(audit)
        `when`(auditInner.findByAuditCode("AUD-1")).thenReturn(audit)
        `when`(auditInner.findFirstByWarehouseCodeAndSkuCodeOrderByIdDesc("WH-1", "SKU-1")).thenReturn(audit)
        `when`(auditInner.findByWarehouseCodeAndSkuCodeOrderByIdAsc("WH-1", "SKU-1")).thenReturn(listOf(audit))
        `when`(auditInner.search("WH-1", null, "COST_POSTED", pageable)).thenReturn(PageImpl(listOf(audit), pageable, 1))
        assertThat(auditAdapter.save(audit)).isSameAs(audit)
        assertThat(auditAdapter.findByAuditCode("AUD-1")).isSameAs(audit)
        assertThat(auditAdapter.findLatestByWarehouseAndSku("WH-1", "SKU-1")).isSameAs(audit)
        assertThat(auditAdapter.findByWarehouseAndSkuOrderByIdAsc("WH-1", "SKU-1")).containsExactly(audit)
        assertThat(auditAdapter.search("WH-1", "", "COST_POSTED", pageable).totalElements).isEqualTo(1)
    }

    @Test
    fun `in-memory cost repositories filter and paginate correctly`() {
        val ledgerRepo = InMemoryInventoryCostLedgerRepository()
        ledgerRepo.save(InventoryCostLedger().apply { warehouseCode = "WH-1"; skuCode = "SKU-1"; ledgerCode = "CL-1"; idempotencyKey = "K1"; periodKey = "2026-12"; sourceDocCode = "IB-1" })
        ledgerRepo.save(InventoryCostLedger().apply { warehouseCode = "WH-2"; skuCode = "SKU-2"; ledgerCode = "CL-2"; idempotencyKey = "K2"; periodKey = "2026-11"; sourceDocCode = "IB-2" })
        assertThat(ledgerRepo.findByLedgerCode("CL-1")).isNotNull
        assertThat(ledgerRepo.search("WH-1", null, "2026-12", "IB-1", PageRequest.of(0, 1)).totalElements).isEqualTo(1)

        val snapRepo = InMemoryInventoryCostSnapshotRepository()
        snapRepo.save(InventoryCostSnapshot().apply { warehouseCode = "WH-1"; skuCode = "SKU-1" })
        snapRepo.save(InventoryCostSnapshot().apply { warehouseCode = "WH-2"; skuCode = "SKU-2" })
        assertThat(snapRepo.search("WH-1", null, PageRequest.of(0, 10)).totalElements).isEqualTo(1)

        val priceRepo = InMemoryInventoryCostPriceSnapshotRepository()
        priceRepo.save(InventoryCostPriceSnapshot().apply { warehouseCode = "WH-1"; skuCode = "SKU-1"; projectionEpoch = 1L; snapshotVersion = 1L; isActive = false })
        priceRepo.save(InventoryCostPriceSnapshot().apply { warehouseCode = "WH-1"; skuCode = "SKU-1"; projectionEpoch = 2L; snapshotVersion = 1L; isActive = true })
        assertThat(priceRepo.search("WH-1", "SKU-1", 2L, true, PageRequest.of(0, 10)).totalElements).isEqualTo(1)

        val varRepo = InMemoryCostVarianceEntryRepository()
        varRepo.save(CostVarianceEntry().apply { warehouseCode = "WH-1"; skuCode = "SKU-1"; periodKey = "2026-12"; varianceType = CostVarianceType.MISSING_COST_BASIS })
        assertThat(varRepo.search("WH-1", null, "2026-12", CostVarianceType.MISSING_COST_BASIS, PageRequest.of(0, 10)).totalElements).isEqualTo(1)

        val transitRepo = InMemoryTransferInTransitCostRepository()
        transitRepo.save(TransferInTransitCost().apply { shipmentCode = "MPS-1"; transferOrderCode = "TO-1"; toWarehouseCode = "WH-2"; skuCode = "SKU-1"; status = TransferTransitCostStatus.IN_TRANSIT })
        assertThat(transitRepo.findByShipmentCode("MPS-1")).hasSize(1)
        assertThat(transitRepo.search("MPS-1", "TO-1", "WH-2", TransferTransitCostStatus.IN_TRANSIT, PageRequest.of(0, 10)).totalElements).isEqualTo(1)

        val auditRepo = InMemoryInventoryCostAuditLogRepository()
        auditRepo.save(InventoryCostAuditLog().apply { auditCode = "AUD-1"; warehouseCode = "WH-1"; skuCode = "SKU-1"; actionType = "COST_POSTED" })
        assertThat(auditRepo.findByAuditCode("AUD-1")).isNotNull
        assertThat(auditRepo.search("WH-1", "SKU-1", "COST_POSTED", PageRequest.of(0, 10)).totalElements).isEqualTo(1)

        val adjRepo = InMemoryInventoryCostAdjustmentRepository()
        adjRepo.save(InventoryCostAdjustment().apply { adjustmentCode = "ADJ-1"; warehouseCode = "WH-1"; skuCode = "SKU-1"; adjustmentType = CostAdjustmentType.BLUE_DEDUCTION; periodKey = "2026-12" })
        assertThat(adjRepo.findByAdjustmentCode("ADJ-1")).isNotNull
        assertThat(adjRepo.search("WH-1", "SKU-1", CostAdjustmentType.BLUE_DEDUCTION, "2026-12", PageRequest.of(0, 10)).totalElements).isEqualTo(1)

        val periodRepo = InMemoryCostAccountingPeriodRepository()
        periodRepo.save(CostAccountingPeriod().apply { periodKey = "2026-11"; status = AccountingPeriodStatus.CLOSED })
        periodRepo.save(CostAccountingPeriod().apply { periodKey = "2026-12"; status = AccountingPeriodStatus.OPEN })
        assertThat(periodRepo.findLatestClosed()?.periodKey).isEqualTo("2026-11")
        assertThat(periodRepo.existsEarlierOpenPeriod("2026-12")).isFalse()

        val pSnapRepo = InMemoryInventoryCostPeriodSnapshotRepository()
        pSnapRepo.save(InventoryCostPeriodSnapshot().apply { periodKey = "2026-11"; warehouseCode = "WH-1"; skuCode = "SKU-1" })
        assertThat(pSnapRepo.findLatestForWarehouseAndSku("WH-1", "SKU-1")?.periodKey).isEqualTo("2026-11")
        assertThat(pSnapRepo.findByPeriodKey("2026-11")).hasSize(1)
    }

    @Test
    fun `step 4 JPA adapters delegate adjustment, period, period-snapshot, and extended ledger and price-snapshot methods`() {
        val adj = InventoryCostAdjustment().apply { id = 10L; adjustmentCode = "ADJ-1" }
        val adjAdapter = JpaInventoryCostAdjustmentRepositoryAdapter(adjustmentInner)
        `when`(adjustmentInner.save(adj)).thenReturn(adj)
        `when`(adjustmentInner.findById(10L)).thenReturn(Optional.of(adj))
        `when`(adjustmentInner.findAll()).thenReturn(listOf(adj))
        `when`(adjustmentInner.findAll(pageable)).thenReturn(PageImpl(listOf(adj), pageable, 1))
        `when`(adjustmentInner.existsById(10L)).thenReturn(true)
        `when`(adjustmentInner.findByAdjustmentCode("ADJ-1")).thenReturn(adj)
        `when`(adjustmentInner.search("WH-1", null, CostAdjustmentType.BLUE_DEDUCTION, "2026-12", pageable))
            .thenReturn(PageImpl(listOf(adj), pageable, 1))
        assertThat(adjAdapter.save(adj)).isSameAs(adj)
        assertThat(adjAdapter.findById(10L)).isSameAs(adj)
        assertThat(adjAdapter.findAll()).containsExactly(adj)
        assertThat(adjAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(adjAdapter.deleteById(10L)).isTrue()
        assertThat(adjAdapter.findByAdjustmentCode("ADJ-1")).isSameAs(adj)
        assertThat(adjAdapter.search("WH-1", " ", CostAdjustmentType.BLUE_DEDUCTION, "2026-12", pageable).totalElements).isEqualTo(1)

        val period = CostAccountingPeriod().apply { id = 11L; periodKey = "2026-11"; status = AccountingPeriodStatus.CLOSED }
        val periodAdapter = JpaCostAccountingPeriodRepositoryAdapter(periodInner)
        `when`(periodInner.save(period)).thenReturn(period)
        `when`(periodInner.findById(11L)).thenReturn(Optional.of(period))
        `when`(periodInner.findAll()).thenReturn(listOf(period))
        `when`(periodInner.findAll(pageable)).thenReturn(PageImpl(listOf(period), pageable, 1))
        `when`(periodInner.existsById(11L)).thenReturn(false)
        `when`(periodInner.findByPeriodKey("2026-11")).thenReturn(period)
        `when`(periodInner.findAllByOrderByPeriodKeyDesc()).thenReturn(listOf(period))
        `when`(periodInner.findFirstByStatusOrderByPeriodKeyDesc(AccountingPeriodStatus.CLOSED)).thenReturn(period)
        `when`(periodInner.existsEarlierNotClosed("2026-12", AccountingPeriodStatus.CLOSED)).thenReturn(false)
        assertThat(periodAdapter.save(period)).isSameAs(period)
        assertThat(periodAdapter.findById(11L)).isSameAs(period)
        assertThat(periodAdapter.findAll()).containsExactly(period)
        assertThat(periodAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(periodAdapter.deleteById(11L)).isFalse()
        assertThat(periodAdapter.findByPeriodKey("2026-11")).isSameAs(period)
        assertThat(periodAdapter.findAllOrderByPeriodKeyDesc()).containsExactly(period)
        assertThat(periodAdapter.findLatestClosed()).isSameAs(period)
        assertThat(periodAdapter.existsEarlierOpenPeriod("2026-12")).isFalse()

        val pSnap = InventoryCostPeriodSnapshot().apply { id = 12L; periodKey = "2026-11"; warehouseCode = "WH-1"; skuCode = "SKU-1" }
        val pSnapAdapter = JpaInventoryCostPeriodSnapshotRepositoryAdapter(periodSnapshotInner)
        `when`(periodSnapshotInner.save(pSnap)).thenReturn(pSnap)
        `when`(periodSnapshotInner.findById(12L)).thenReturn(Optional.of(pSnap))
        `when`(periodSnapshotInner.findAll()).thenReturn(listOf(pSnap))
        `when`(periodSnapshotInner.findAll(pageable)).thenReturn(PageImpl(listOf(pSnap), pageable, 1))
        `when`(periodSnapshotInner.existsById(12L)).thenReturn(true)
        `when`(periodSnapshotInner.findByPeriodKeyAndWarehouseCodeAndSkuCode("2026-11", "WH-1", "SKU-1")).thenReturn(pSnap)
        `when`(periodSnapshotInner.findFirstByWarehouseCodeAndSkuCodeOrderByPeriodKeyDesc("WH-1", "SKU-1")).thenReturn(pSnap)
        `when`(periodSnapshotInner.findByPeriodKeyOrderByWarehouseCodeAscSkuCodeAsc("2026-11")).thenReturn(listOf(pSnap))
        assertThat(pSnapAdapter.save(pSnap)).isSameAs(pSnap)
        assertThat(pSnapAdapter.findById(12L)).isSameAs(pSnap)
        assertThat(pSnapAdapter.findAll()).containsExactly(pSnap)
        assertThat(pSnapAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(pSnapAdapter.deleteById(12L)).isTrue()
        assertThat(pSnapAdapter.findByPeriodKeyAndWarehouseCodeAndSkuCode("2026-11", "WH-1", "SKU-1")).isSameAs(pSnap)
        assertThat(pSnapAdapter.findLatestForWarehouseAndSku("WH-1", "SKU-1")).isSameAs(pSnap)
        assertThat(pSnapAdapter.findByPeriodKey("2026-11")).containsExactly(pSnap)

        val now = LocalDateTime.of(2026, 12, 10, 10, 0)
        val ledgerAdapter = JpaInventoryCostLedgerRepositoryAdapter(ledgerInner)
        `when`(ledgerInner.findByReversalOfLedgerId(1L)).thenReturn(null)
        `when`(ledgerInner.findBySourceDocCodeAndWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc("IB-1", "WH-1", "SKU-1")).thenReturn(emptyList())
        `when`(ledgerInner.findByWarehouseCodeAndSkuCodeAndLedgerSeqGreaterThanOrderByLedgerSeqAsc("WH-1", "SKU-1", 0L)).thenReturn(emptyList())
        `when`(ledgerInner.findDistinctPeriodKeysBefore("2026-12")).thenReturn(listOf("2026-11"))
        assertThat(ledgerAdapter.findByReversalOfLedgerId(1L)).isNull()
        assertThat(ledgerAdapter.findBySourceDocCodeAndWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc("IB-1", "WH-1", "SKU-1")).isEmpty()
        assertThat(ledgerAdapter.findByWarehouseCodeAndSkuCodeAndLedgerSeqGreaterThanOrderByLedgerSeqAsc("WH-1", "SKU-1", 0L)).isEmpty()
        assertThat(ledgerAdapter.findDistinctPeriodKeysBefore("2026-12")).containsExactly("2026-11")

        val priceAdapter = JpaInventoryCostPriceSnapshotRepositoryAdapter(priceSnapshotInner)
        `when`(priceSnapshotInner.findByWarehouseCodeAndSkuCodeAndProjectionEpochOrderBySnapshotVersionAsc("WH-1", "SKU-1", 1L)).thenReturn(emptyList())
        `when`(priceSnapshotInner.findFirstByWarehouseCodeAndSkuCodeAndIsActiveTrueAndEffectiveAtLessThanEqualOrderByEffectiveAtDescSnapshotVersionDesc("WH-1", "SKU-1", now)).thenReturn(null)
        `when`(priceSnapshotInner.markActiveSuperseded("WH-1", "SKU-1", 2L)).thenReturn(2)
        assertThat(priceAdapter.findByWarehouseCodeAndSkuCodeAndProjectionEpochOrderBySnapshotVersionAsc("WH-1", "SKU-1", 1L)).isEmpty()
        assertThat(priceAdapter.findActiveAsOf("WH-1", "SKU-1", now)).isNull()
        assertThat(priceAdapter.markActiveSuperseded("WH-1", "SKU-1", 2L)).isEqualTo(2)
    }
}
