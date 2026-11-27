package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.InventoryQtyType
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.inventory.entity.InventoryTransaction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest

class InMemoryInventoryTransactionRepositoryTest {

    private lateinit var repo: InMemoryInventoryTransactionRepository

    @BeforeEach
    fun setUp() {
        repo = InMemoryInventoryTransactionRepository()
        repo.save(tx("WH-1", "SKU-A", 10, "REF-1"))
        repo.save(tx("WH-1", "SKU-B", 20, "REF-2"))
        repo.save(tx("WH-2", "SKU-A", 30, "REF-3"))
        repo.save(tx("WH-1", "SKU-A", 40, "REF-4"))
        repo.save(tx("WH-1", "SKU-A", 50, "REF-5"))
    }

    @Test
    fun `findByWarehouseAndSku without filters returns all in descending id order with pagination`() {
        val page0 = repo.findByWarehouseAndSku(null, null, PageRequest.of(0, 2))
        assertThat(page0.totalElements).isEqualTo(5)
        assertThat(page0.content.map { it.referenceCode }).containsExactly("REF-5", "REF-4")

        val page1 = repo.findByWarehouseAndSku(null, null, PageRequest.of(1, 2))
        assertThat(page1.totalElements).isEqualTo(5)
        assertThat(page1.content.map { it.referenceCode }).containsExactly("REF-3", "REF-2")

        val pageEmpty = repo.findByWarehouseAndSku(null, null, PageRequest.of(10, 2))
        assertThat(pageEmpty.totalElements).isEqualTo(5)
        assertThat(pageEmpty.content).isEmpty()
    }

    @Test
    fun `findByWarehouseAndSku filters by warehouseCode only`() {
        val page = repo.findByWarehouseAndSku("WH-1", null, PageRequest.of(0, 10))
        assertThat(page.totalElements).isEqualTo(4)
        assertThat(page.content.map { it.referenceCode }).containsExactly("REF-5", "REF-4", "REF-2", "REF-1")
    }

    @Test
    fun `findByWarehouseAndSku filters by skuCode only`() {
        val page = repo.findByWarehouseAndSku(null, "SKU-A", PageRequest.of(0, 10))
        assertThat(page.totalElements).isEqualTo(4)
        assertThat(page.content.map { it.referenceCode }).containsExactly("REF-5", "REF-4", "REF-3", "REF-1")
    }

    @Test
    fun `findByWarehouseAndSku filters by both warehouseCode and skuCode with pagination`() {
        val page0 = repo.findByWarehouseAndSku("WH-1", "SKU-A", PageRequest.of(0, 2))
        assertThat(page0.totalElements).isEqualTo(3)
        assertThat(page0.content.map { it.referenceCode }).containsExactly("REF-5", "REF-4")

        val page1 = repo.findByWarehouseAndSku("WH-1", "SKU-A", PageRequest.of(1, 2))
        assertThat(page1.totalElements).isEqualTo(3)
        assertThat(page1.content.map { it.referenceCode }).containsExactly("REF-1")
    }

    @Test
    fun `findByWarehouseAndSku treats blank filters as null`() {
        val page = repo.findByWarehouseAndSku("", "   ", PageRequest.of(0, 10))
        assertThat(page.totalElements).isEqualTo(5)
    }

    private fun tx(wh: String, sku: String, qty: Int, ref: String) = InventoryTransaction().apply {
        warehouseCode = wh
        skuCode = sku
        txType = InventoryTxType.PURCHASE_INBOUND
        qtyType = InventoryQtyType.AVAILABLE
        quantity = qty
        balanceBefore = 0
        balanceAfter = qty
        referenceCode = ref
        referenceType = "TEST"
    }
}
