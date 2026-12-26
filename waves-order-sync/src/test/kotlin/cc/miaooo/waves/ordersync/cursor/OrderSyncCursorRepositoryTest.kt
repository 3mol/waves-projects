package cc.miaooo.waves.ordersync.cursor

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.cursor.entity.OrderSyncCursor
import cc.miaooo.waves.ordersync.cursor.repository.InMemoryOrderSyncCursorRepository
import cc.miaooo.waves.ordersync.cursor.repository.jpa.JpaOrderSyncCursorRepositoryAdapter
import cc.miaooo.waves.ordersync.cursor.repository.jpa.JpaOrderSyncCursorRepositoryInner
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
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

@Tag("order-sync")
@ExtendWith(MockitoExtension::class)
class OrderSyncCursorRepositoryTest {

    @Mock private lateinit var inner: JpaOrderSyncCursorRepositoryInner

    @Test
    fun `InMemoryOrderSyncCursorRepository stores and finds by adapterKey`() {
        val repo = InMemoryOrderSyncCursorRepository()
        val cursor = OrderSyncCursor().apply {
            adapterKey = "MEDUSA:MEDUSA"
            salesPlatform = SalesPlatform.INDEPENDENT
            shopCode = "MEDUSA"
            cursorTimestamp = "2026-12-26T03:16:23.626Z"
            lastOrderId = "order_1"
            version = 1L
        }

        assertThat(repo.findByAdapterKey("MEDUSA:MEDUSA")).isNull()
        val saved = repo.save(cursor)
        val found = repo.findByAdapterKey("MEDUSA:MEDUSA")

        assertThat(found).isNotNull
        assertThat(found?.id).isEqualTo(saved.id)
        assertThat(found?.salesPlatform).isEqualTo(SalesPlatform.INDEPENDENT)
        assertThat(found?.shopCode).isEqualTo("MEDUSA")
        assertThat(found?.cursorTimestamp).isEqualTo("2026-12-26T03:16:23.626Z")
        assertThat(found?.lastOrderId).isEqualTo("order_1")
        assertThat(found?.version).isEqualTo(1L)
        assertThat(repo.findByAdapterKey("OTHER")).isNull()
    }

    @Test
    fun `JpaOrderSyncCursorRepositoryAdapter delegates all operations`() {
        val adapter = JpaOrderSyncCursorRepositoryAdapter(inner)
        val cursor = OrderSyncCursor().apply {
            id = 10L
            adapterKey = "MEDUSA:MEDUSA"
            salesPlatform = SalesPlatform.INDEPENDENT
            shopCode = "MEDUSA"
            cursorTimestamp = "2026-12-26T03:16:23.626Z"
            lastOrderId = "order_1"
        }
        val pageable = PageRequest.of(0, 10)
        val page = PageImpl(listOf(cursor), pageable, 1)

        `when`(inner.save(cursor)).thenReturn(cursor)
        `when`(inner.findById(10L)).thenReturn(Optional.of(cursor))
        `when`(inner.findById(99L)).thenReturn(Optional.empty())
        `when`(inner.findAll()).thenReturn(listOf(cursor))
        `when`(inner.findAll(pageable)).thenReturn(page)
        `when`(inner.existsById(10L)).thenReturn(true)
        `when`(inner.existsById(99L)).thenReturn(false)
        `when`(inner.findByAdapterKey("MEDUSA:MEDUSA")).thenReturn(cursor)

        assertThat(adapter.save(cursor)).isSameAs(cursor)
        assertThat(adapter.findById(10L)).isSameAs(cursor)
        assertThat(adapter.findById(99L)).isNull()
        assertThat(adapter.findAll()).containsExactly(cursor)
        assertThat(adapter.findAll(pageable)).isSameAs(page)
        assertThat(adapter.deleteById(10L)).isTrue()
        assertThat(adapter.deleteById(99L)).isFalse()
        assertThat(adapter.findByAdapterKey("MEDUSA:MEDUSA")).isSameAs(cursor)

        verify(inner).deleteById(10L)
        verify(inner, never()).deleteById(99L)
    }
}
