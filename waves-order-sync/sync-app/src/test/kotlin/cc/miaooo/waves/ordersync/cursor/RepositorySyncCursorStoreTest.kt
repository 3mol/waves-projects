package cc.miaooo.waves.ordersync.cursor

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.cursor.repository.InMemoryOrderSyncCursorRepository
import cc.miaooo.waves.ordersync.spi.CursorRecord
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class RepositorySyncCursorStoreTest {

    @Test
    fun `saves updates and reads cursor record through repository port`() {
        val repo = InMemoryOrderSyncCursorRepository()
        val store = RepositorySyncCursorStore(repo)

        assertThat(store.findByAdapterKey("MEDUSA:MEDUSA")).isNull()

        val created = store.save(
            CursorRecord(
                adapterKey = "MEDUSA:MEDUSA",
                salesPlatform = SalesPlatform.INDEPENDENT,
                shopCode = "MEDUSA",
                cursorTimestamp = "2026-12-26T01:00:00Z",
                lastOrderId = "ord_1",
            ),
        )
        assertThat(created.lastOrderId).isEqualTo("ord_1")
        assertThat(store.findByAdapterKey("MEDUSA:MEDUSA")?.cursorTimestamp).isEqualTo("2026-12-26T01:00:00Z")

        val updated = store.save(created.copy(cursorTimestamp = "2026-12-26T02:00:00Z", lastOrderId = "ord_2"))
        assertThat(updated.lastOrderId).isEqualTo("ord_2")
        assertThat(repo.findAll()).hasSize(1)
    }
}
