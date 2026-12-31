package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.inventory.entity.LogicalInventory
import cc.miaooo.waves.inventory.entity.LogicalInventoryFlow
import cc.miaooo.waves.inventory.entity.ShopSkuInventoryRule
import cc.miaooo.waves.inventory.repository.InMemoryLogicalInventoryFlowRepository
import cc.miaooo.waves.inventory.repository.InMemoryLogicalInventoryRepository
import cc.miaooo.waves.inventory.repository.InMemoryShopSkuInventoryRuleRepository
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
import java.util.Optional

@ExtendWith(MockitoExtension::class)
class JpaChannelInventoryRepositoryAdapterTest {

    @Mock private lateinit var skuRuleInner: JpaShopSkuInventoryRuleRepositoryInner
    @Mock private lateinit var logicalInner: JpaLogicalInventoryRepositoryInner
    @Mock private lateinit var flowInner: JpaLogicalInventoryFlowRepositoryInner

    @Test
    fun `JpaShopSkuInventoryRuleRepositoryAdapter delegates all operations`() {
        val adapter = JpaShopSkuInventoryRuleRepositoryAdapter(skuRuleInner)
        val rule = ShopSkuInventoryRule().apply { id = 1L; shopCode = "SHOP-A"; skuCode = "SKU-1" }
        val pageable = PageRequest.of(0, 10)
        val page = PageImpl(listOf(rule), pageable, 1)

        `when`(skuRuleInner.save(rule)).thenReturn(rule)
        `when`(skuRuleInner.findById(1L)).thenReturn(Optional.of(rule))
        `when`(skuRuleInner.findAll()).thenReturn(listOf(rule))
        `when`(skuRuleInner.findAll(pageable)).thenReturn(page)
        `when`(skuRuleInner.existsById(1L)).thenReturn(true)
        `when`(skuRuleInner.existsById(99L)).thenReturn(false)
        `when`(skuRuleInner.findByShopCodeAndSkuCode("SHOP-A", "SKU-1")).thenReturn(rule)
        `when`(skuRuleInner.findByShopCodeOrderBySkuCodeAsc("SHOP-A")).thenReturn(listOf(rule))
        `when`(skuRuleInner.findBySkuCodeOrderByShopCodeAsc("SKU-1")).thenReturn(listOf(rule))
        `when`(skuRuleInner.findAllByOrderByShopCodeAscSkuCodeAsc()).thenReturn(listOf(rule))
        `when`(skuRuleInner.deleteByShopCodeAndSkuCode("SHOP-A", "SKU-1")).thenReturn(1L)

        assertThat(adapter.save(rule)).isSameAs(rule)
        assertThat(adapter.findById(1L)).isSameAs(rule)
        assertThat(adapter.findAll()).containsExactly(rule)
        assertThat(adapter.findAll(pageable)).isSameAs(page)
        assertThat(adapter.deleteById(1L)).isTrue()
        assertThat(adapter.deleteById(99L)).isFalse()
        assertThat(adapter.findByShopCodeAndSkuCode("SHOP-A", "SKU-1")).isSameAs(rule)
        assertThat(adapter.listByShopCode("SHOP-A")).containsExactly(rule)
        assertThat(adapter.listBySkuCode("SKU-1")).containsExactly(rule)
        assertThat(adapter.findAllOrdered()).containsExactly(rule)
        assertThat(adapter.deleteByShopCodeAndSkuCode("SHOP-A", "SKU-1")).isTrue()

        verify(skuRuleInner).deleteById(1L)
        verify(skuRuleInner, never()).deleteById(99L)
    }

    @Test
    fun `JpaLogicalInventoryRepositoryAdapter delegates CRUD and normalized search`() {
        val adapter = JpaLogicalInventoryRepositoryAdapter(logicalInner)
        val entity = LogicalInventory().apply {
            id = 2L
            shopCode = "SHOP-A"
            skuCode = "SKU-1"
            scopeKey = "GLOBAL"
            logicalMode = LogicalStockMode.SHARED_POOL
        }
        val pageable = PageRequest.of(0, 10)
        val page = PageImpl(listOf(entity), pageable, 1)

        `when`(logicalInner.save(entity)).thenReturn(entity)
        `when`(logicalInner.findById(2L)).thenReturn(Optional.of(entity))
        `when`(logicalInner.findAll()).thenReturn(listOf(entity))
        `when`(logicalInner.findAll(pageable)).thenReturn(page)
        `when`(logicalInner.existsById(2L)).thenReturn(true)
        `when`(logicalInner.findByShopCodeAndSkuCode("SHOP-A", "SKU-1")).thenReturn(entity)
        `when`(logicalInner.findBySkuCodeOrderByShopCodeAsc("SKU-1")).thenReturn(listOf(entity))
        `when`(logicalInner.findByShopCodeOrderBySkuCodeAsc("SHOP-A")).thenReturn(listOf(entity))
        `when`(logicalInner.search("SHOP-A", null, "GLOBAL", pageable)).thenReturn(page)
        `when`(logicalInner.deleteByShopCodeAndSkuCode("SHOP-A", "SKU-1")).thenReturn(1L)

        assertThat(adapter.save(entity)).isSameAs(entity)
        assertThat(adapter.findById(2L)).isSameAs(entity)
        assertThat(adapter.findAll()).containsExactly(entity)
        assertThat(adapter.findAll(pageable)).isSameAs(page)
        assertThat(adapter.deleteById(2L)).isTrue()
        assertThat(adapter.findByShopCodeAndSkuCode("SHOP-A", "SKU-1")).isSameAs(entity)
        assertThat(adapter.listBySkuCode("SKU-1")).containsExactly(entity)
        assertThat(adapter.listByShopCode("SHOP-A")).containsExactly(entity)
        assertThat(adapter.search(" shop-a ", "  ", "GLOBAL", pageable)).isSameAs(page)
        assertThat(adapter.deleteByShopCodeAndSkuCode("SHOP-A", "SKU-1")).isTrue()
    }

    @Test
    fun `JpaLogicalInventoryFlowRepositoryAdapter dispatches all 4 filter paths`() {
        val adapter = JpaLogicalInventoryFlowRepositoryAdapter(flowInner)
        val flow = LogicalInventoryFlow().apply {
            id = 3L
            shopCode = "SHOP-A"
            skuCode = "SKU-1"
            triggerReason = ChannelRecalcTriggerReason.INVENTORY_CHANGED
        }
        val pageable = PageRequest.of(0, 10)
        val page = PageImpl(listOf(flow), pageable, 1)

        `when`(flowInner.save(flow)).thenReturn(flow)
        `when`(flowInner.findById(3L)).thenReturn(Optional.of(flow))
        `when`(flowInner.findAll()).thenReturn(listOf(flow))
        `when`(flowInner.findAll(pageable)).thenReturn(page)
        `when`(flowInner.existsById(3L)).thenReturn(true)
        `when`(flowInner.findByShopCodeAndSkuCodeOrderByCreatedAtDescIdDesc("SHOP-A", "SKU-1", pageable)).thenReturn(page)
        `when`(flowInner.findByShopCodeOrderByCreatedAtDescIdDesc("SHOP-A", pageable)).thenReturn(page)
        `when`(flowInner.findBySkuCodeOrderByCreatedAtDescIdDesc("SKU-1", pageable)).thenReturn(page)
        `when`(flowInner.findAllByOrderByCreatedAtDescIdDesc(pageable)).thenReturn(page)

        assertThat(adapter.save(flow)).isSameAs(flow)
        assertThat(adapter.findById(3L)).isSameAs(flow)
        assertThat(adapter.findAll()).containsExactly(flow)
        assertThat(adapter.findAll(pageable)).isSameAs(page)
        assertThat(adapter.deleteById(3L)).isTrue()

        assertThat(adapter.search("shop-a", "SKU-1", pageable)).isSameAs(page)
        assertThat(adapter.search("SHOP-A", "  ", pageable)).isSameAs(page)
        assertThat(adapter.search(null, "SKU-1", pageable)).isSameAs(page)
        assertThat(adapter.search(null, "", pageable)).isSameAs(page)
    }

    @Test
    fun `InMemory repositories support full filter and delete semantics`() {
        val skuRuleRepo = InMemoryShopSkuInventoryRuleRepository()
        val savedRule = skuRuleRepo.save(ShopSkuInventoryRule().apply { shopCode = "SHOP-A"; skuCode = "SKU-1" })
        assertThat(skuRuleRepo.deleteByShopCodeAndSkuCode("SHOP-A", "MISSING")).isFalse()
        assertThat(skuRuleRepo.listByShopCode("SHOP-A")).containsExactly(savedRule)

        val logicalRepo = InMemoryLogicalInventoryRepository()
        val l1 = logicalRepo.save(LogicalInventory().apply { shopCode = "SHOP-A"; skuCode = "SKU-1"; scopeKey = "GLOBAL" })
        assertThat(logicalRepo.listByShopCode("SHOP-A")).containsExactly(l1)
        assertThat(logicalRepo.listBySkuCode("SKU-1")).containsExactly(l1)
        assertThat(logicalRepo.search(null, null, null, PageRequest.of(0, 10)).totalElements).isEqualTo(1L)
        assertThat(logicalRepo.deleteByShopCodeAndSkuCode("SHOP-A", "SKU-1")).isTrue()
        assertThat(logicalRepo.deleteByShopCodeAndSkuCode("SHOP-A", "SKU-1")).isFalse()

        val flowRepo = InMemoryLogicalInventoryFlowRepository()
        val f1 = flowRepo.save(LogicalInventoryFlow().apply { shopCode = "SHOP-A"; skuCode = "SKU-1" })
        assertThat(flowRepo.search(null, null, PageRequest.of(0, 10)).content).containsExactly(f1)
    }
}
