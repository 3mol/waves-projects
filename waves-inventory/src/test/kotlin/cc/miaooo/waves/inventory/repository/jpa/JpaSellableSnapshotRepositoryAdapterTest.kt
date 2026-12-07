package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SellableStockSource
import cc.miaooo.waves.inventory.entity.SellableInventorySnapshot
import cc.miaooo.waves.inventory.repository.InMemorySellableInventorySnapshotRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import java.time.LocalDateTime
import java.util.Optional

@ExtendWith(MockitoExtension::class)
class JpaSellableSnapshotRepositoryAdapterTest {

    @Mock
    private lateinit var inner: JpaSellableInventorySnapshotRepositoryInner

    @Test
    fun `JpaSellableInventorySnapshotRepositoryAdapter delegates all operations`() {
        val adapter = JpaSellableInventorySnapshotRepositoryAdapter(inner)
        val snap = SellableInventorySnapshot().apply {
            id = 1L
            shopCode = "SHOP-A"
            platformSku = "PSKU-1"
            skuCode = "SKU-1"
            salesPlatform = SalesPlatform.AMAZON
            sellableSource = SellableStockSource.LOGICAL
            scopeKey = "GLOBAL"
            lastCalculatedAt = LocalDateTime.of(2026, 12, 7, 10, 0)
        }
        val pageable = PageRequest.of(0, 10)
        val page = PageImpl(listOf(snap), pageable, 1)

        `when`(inner.save(snap)).thenReturn(snap)
        `when`(inner.findById(1L)).thenReturn(Optional.of(snap))
        `when`(inner.findAll()).thenReturn(listOf(snap))
        `when`(inner.findAll(pageable)).thenReturn(page)
        `when`(inner.existsById(1L)).thenReturn(true)
        `when`(inner.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-1")).thenReturn(snap)
        `when`(inner.findBySkuCodeOrderByShopCodeAscPlatformSkuAsc("SKU-1")).thenReturn(listOf(snap))
        `when`(inner.findByShopCodeOrderByPlatformSkuAsc("SHOP-A")).thenReturn(listOf(snap))
        `when`(inner.search("SHOP-A", "SKU-1", "PSKU-1", pageable)).thenReturn(page)
        `when`(inner.findDistinctSkuCodes()).thenReturn(listOf("SKU-1"))

        assertThat(adapter.save(snap)).isSameAs(snap)
        assertThat(adapter.findById(1L)).isSameAs(snap)
        assertThat(adapter.findAll()).containsExactly(snap)
        assertThat(adapter.findAll(pageable)).isSameAs(page)
        assertThat(adapter.deleteById(1L)).isTrue()
        assertThat(adapter.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-1")).isSameAs(snap)
        assertThat(adapter.listBySkuCode("SKU-1")).containsExactly(snap)
        assertThat(adapter.listByShopCode("SHOP-A")).containsExactly(snap)
        assertThat(adapter.search("shop-a", " SKU-1 ", "PSKU-1", pageable)).isSameAs(page)
        assertThat(adapter.findDistinctSkuCodes()).containsExactly("SKU-1")

        verify(inner).deleteById(1L)
    }

    @Test
    fun `InMemorySellableInventorySnapshotRepository supports search and distinct SKU lookup`() {
        val repo = InMemorySellableInventorySnapshotRepository()
        val s1 = repo.save(
            SellableInventorySnapshot().apply {
                shopCode = "SHOP-A"
                platformSku = "PSKU-1"
                skuCode = "SKU-1"
            },
        )
        assertThat(repo.findByShopCodeAndPlatformSku("SHOP-A", "PSKU-1")).isSameAs(s1)
        assertThat(repo.listBySkuCode("SKU-1")).containsExactly(s1)
        assertThat(repo.listByShopCode("SHOP-A")).containsExactly(s1)
        assertThat(repo.search(null, null, null, PageRequest.of(0, 10)).content).containsExactly(s1)
        assertThat(repo.findDistinctSkuCodes()).containsExactly("SKU-1")
    }
}
