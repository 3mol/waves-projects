package cc.miaooo.waves.ordersync.report

import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.config.InMemoryTransactionConfig
import cc.miaooo.waves.ordersync.report.entity.InventoryReportRecord
import cc.miaooo.waves.ordersync.report.entity.InventoryReportState
import cc.miaooo.waves.ordersync.report.repository.InMemoryInventoryReportRecordRepository
import cc.miaooo.waves.ordersync.report.repository.InMemoryInventoryReportStateRepository
import cc.miaooo.waves.ordersync.report.repository.jpa.JpaInventoryReportRecordRepositoryAdapter
import cc.miaooo.waves.ordersync.report.repository.jpa.JpaInventoryReportRecordRepositoryInner
import cc.miaooo.waves.ordersync.report.repository.jpa.JpaInventoryReportStateRepositoryAdapter
import cc.miaooo.waves.ordersync.report.repository.jpa.JpaInventoryReportStateRepositoryInner
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.transaction.support.DefaultTransactionDefinition
import java.util.Optional

@ExtendWith(MockitoExtension::class)
class JpaInventoryReportRepositoryAdapterTest {

    @Mock private lateinit var stateInner: JpaInventoryReportStateRepositoryInner
    @Mock private lateinit var recordInner: JpaInventoryReportRecordRepositoryInner

    @Test
    fun `JpaInventoryReportStateRepositoryAdapter delegates all operations`() {
        val adapter = JpaInventoryReportStateRepositoryAdapter(stateInner)
        val entity = InventoryReportState().apply {
            id = 1L
            shopCode = "SHOP-A"
            platformSku = "PSKU-1"
            skuCode = "SKU-1"
            salesPlatform = SalesPlatform.AMAZON
        }
        val pageable = PageRequest.of(0, 10)
        val page = PageImpl(listOf(entity), pageable, 1)

        `when`(stateInner.save(entity)).thenReturn(entity)
        `when`(stateInner.findById(1L)).thenReturn(Optional.of(entity))
        `when`(stateInner.findAll()).thenReturn(listOf(entity))
        `when`(stateInner.findAll(pageable)).thenReturn(page)
        `when`(stateInner.existsById(1L)).thenReturn(true)
        `when`(stateInner.existsById(99L)).thenReturn(false)
        `when`(stateInner.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-1")).thenReturn(entity)
        `when`(stateInner.search("SHOP-A", "PSKU-1", SalesPlatform.AMAZON, pageable)).thenReturn(page)

        assertThat(adapter.save(entity)).isSameAs(entity)
        assertThat(adapter.findById(1L)).isSameAs(entity)
        assertThat(adapter.findAll()).containsExactly(entity)
        assertThat(adapter.findAll(pageable)).isSameAs(page)
        assertThat(adapter.deleteById(1L)).isTrue()
        assertThat(adapter.deleteById(99L)).isFalse()
        assertThat(adapter.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-1")).isSameAs(entity)
        assertThat(adapter.search("shop-a", " PSKU-1 ", SalesPlatform.AMAZON, pageable)).isSameAs(page)

        verify(stateInner).deleteById(1L)
        verify(stateInner, never()).deleteById(99L)
    }

    @Test
    fun `JpaInventoryReportRecordRepositoryAdapter delegates all operations`() {
        val adapter = JpaInventoryReportRecordRepositoryAdapter(recordInner)
        val record = InventoryReportRecord().apply {
            id = 2L
            reportRequestId = "req-1"
            shopCode = "SHOP-A"
            platformSku = "PSKU-1"
            skuCode = "SKU-1"
            status = InventoryReportStatus.SUCCESS
        }
        val pageable = PageRequest.of(0, 10)
        val page = PageImpl(listOf(record), pageable, 1)

        `when`(recordInner.save(record)).thenReturn(record)
        `when`(recordInner.findById(2L)).thenReturn(Optional.of(record))
        `when`(recordInner.findAll()).thenReturn(listOf(record))
        `when`(recordInner.findAll(pageable)).thenReturn(page)
        `when`(recordInner.existsById(2L)).thenReturn(true)
        `when`(recordInner.existsById(99L)).thenReturn(false)
        `when`(recordInner.findByReportRequestId("req-1")).thenReturn(record)
        `when`(recordInner.search("SHOP-A", null, InventoryReportStatus.SUCCESS, pageable)).thenReturn(page)

        assertThat(adapter.save(record)).isSameAs(record)
        assertThat(adapter.findById(2L)).isSameAs(record)
        assertThat(adapter.findAll()).containsExactly(record)
        assertThat(adapter.findAll(pageable)).isSameAs(page)
        assertThat(adapter.deleteById(2L)).isTrue()
        assertThat(adapter.deleteById(99L)).isFalse()
        assertThat(adapter.findByReportRequestId("req-1")).isSameAs(record)
        assertThat(adapter.search(" shop-a ", "  ", InventoryReportStatus.SUCCESS, pageable)).isSameAs(page)

        verify(recordInner).deleteById(2L)
        verify(recordInner, never()).deleteById(99L)
    }

    @Test
    fun `InMemory repositories and InMemoryTransactionConfig handle full lifecycle cleanly`() {
        val stateRepo = InMemoryInventoryReportStateRepository()
        val s1 = stateRepo.save(InventoryReportState().apply { shopCode = "SHOP-A"; platformSku = "PSKU-1"; salesPlatform = SalesPlatform.AMAZON })
        assertThat(stateRepo.search(null, null, null, PageRequest.of(0, 10)).content).containsExactly(s1)

        val recordRepo = InMemoryInventoryReportRecordRepository()
        val r1 = recordRepo.save(InventoryReportRecord().apply { reportRequestId = "r-1"; shopCode = "SHOP-A"; platformSku = "PSKU-1" })
        assertThat(recordRepo.search(null, null, null, PageRequest.of(0, 10)).content).containsExactly(r1)

        val txMgr = InMemoryTransactionConfig().transactionManager()
        val status = txMgr.getTransaction(DefaultTransactionDefinition())
        txMgr.commit(status)
        val rollbackStatus = txMgr.getTransaction(DefaultTransactionDefinition())
        txMgr.rollback(rollbackStatus)
    }
}
