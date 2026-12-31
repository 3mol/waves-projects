package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.InventoryTransaction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest

@ExtendWith(MockitoExtension::class)
class JpaInventoryTransactionRepositoryAdapterTest {

    @Mock
    private lateinit var inner: JpaInventoryTransactionRepositoryInner

    private lateinit var adapter: JpaInventoryTransactionRepositoryAdapter

    @BeforeEach
    fun setUp() {
        adapter = JpaInventoryTransactionRepositoryAdapter(inner)
    }

    @Test
    fun `dispatches to composite query when both warehouseCode and skuCode are provided`() {
        val pageable = PageRequest.of(0, 20)
        val expected = PageImpl(listOf(InventoryTransaction()), pageable, 1)
        `when`(inner.findByWarehouseCodeAndSkuCodeOrderByIdDesc("WH-1", "SKU-1", pageable)).thenReturn(expected)

        val actual = adapter.findByWarehouseAndSku("WH-1", "SKU-1", pageable)

        assertThat(actual).isSameAs(expected)
        verify(inner).findByWarehouseCodeAndSkuCodeOrderByIdDesc("WH-1", "SKU-1", pageable)
        verifyNoMoreInteractions(inner)
    }

    @Test
    fun `dispatches to warehouse query when only warehouseCode is provided`() {
        val pageable = PageRequest.of(0, 20)
        val expected = PageImpl(listOf(InventoryTransaction()), pageable, 1)
        `when`(inner.findByWarehouseCodeOrderByIdDesc("WH-1", pageable)).thenReturn(expected)

        val actual = adapter.findByWarehouseAndSku("WH-1", "   ", pageable)

        assertThat(actual).isSameAs(expected)
        verify(inner).findByWarehouseCodeOrderByIdDesc("WH-1", pageable)
        verifyNoMoreInteractions(inner)
    }

    @Test
    fun `dispatches to sku query when only skuCode is provided`() {
        val pageable = PageRequest.of(0, 20)
        val expected = PageImpl(listOf(InventoryTransaction()), pageable, 1)
        `when`(inner.findBySkuCodeOrderByIdDesc("SKU-1", pageable)).thenReturn(expected)

        val actual = adapter.findByWarehouseAndSku("", "SKU-1", pageable)

        assertThat(actual).isSameAs(expected)
        verify(inner).findBySkuCodeOrderByIdDesc("SKU-1", pageable)
        verifyNoMoreInteractions(inner)
    }

    @Test
    fun `dispatches to findAllByOrderByIdDesc when both filters are null or blank`() {
        val pageable = PageRequest.of(0, 20)
        val expected = PageImpl(listOf(InventoryTransaction()), pageable, 1)
        `when`(inner.findAllByOrderByIdDesc(pageable)).thenReturn(expected)

        val actual = adapter.findByWarehouseAndSku(null, "", pageable)

        assertThat(actual).isSameAs(expected)
        verify(inner).findAllByOrderByIdDesc(pageable)
        verifyNoMoreInteractions(inner)
    }
}
