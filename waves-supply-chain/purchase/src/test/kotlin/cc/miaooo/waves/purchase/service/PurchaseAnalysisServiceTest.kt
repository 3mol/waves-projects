package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.purchase.entity.PurchaseOrder
import cc.miaooo.waves.purchase.entity.PurchaseOrderItem
import cc.miaooo.waves.purchase.entity.Supplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal

@Tag("purchase")
@ExtendWith(MockitoExtension::class)
class PurchaseAnalysisServiceTest {

    @Mock private lateinit var purchaseOrderService: PurchaseOrderService
    @Mock private lateinit var supplierService: SupplierService

    private lateinit var service: PurchaseAnalysisService

    @BeforeEach
    fun setUp() {
        service = PurchaseAnalysisService(purchaseOrderService, supplierService)
    }

    private fun po(
        code: String,
        supplierCode: String = "SUP-1",
        status: PurchaseOrderStatus = PurchaseOrderStatus.CONFIRMED,
        skuCode: String = "SKU-1",
        quantity: Int = 1,
        unitPrice: String = "4.00",
    ) = PurchaseOrder().apply {
        purchaseOrderCode = code
        this.supplierCode = supplierCode
        this.status = status
        totalAmount = BigDecimal(quantity).multiply(BigDecimal(unitPrice))
        items = mutableListOf(
            PurchaseOrderItem(skuCode = skuCode, quantity = quantity, unitPrice = BigDecimal(unitPrice))
        )
    }

    private fun supplier(code: String) = Supplier().apply { this.code = code; name = "供应商-$code" }

    @Test
    @DisplayName("analyzeBySupplier：按供应商聚合并过滤未生效单据")
    fun shouldAggregateBySupplierWithStatusFilter() {
        `when`(purchaseOrderService.findAll()).thenReturn(
            listOf(
                po("PO-1", supplierCode = "SUP-1", status = PurchaseOrderStatus.CONFIRMED, quantity = 2, unitPrice = "10.00"),
                po("PO-2", supplierCode = "SUP-1", status = PurchaseOrderStatus.DRAFT, quantity = 9, unitPrice = "99.00"),
                po("PO-3", supplierCode = "SUP-2", status = PurchaseOrderStatus.SHIPPED, quantity = 1, unitPrice = "5.00"),
                po("PO-4", supplierCode = "SUP-2", status = PurchaseOrderStatus.CANCELLED, quantity = 9, unitPrice = "99.00"),
            )
        )
        `when`(supplierService.findByCode("SUP-1")).thenReturn(supplier("SUP-1"))
        `when`(supplierService.findByCode("SUP-2")).thenReturn(supplier("SUP-2"))

        val result = service.analyzeBySupplier()

        assertThat(result).hasSize(2)
        val sup1 = result.first { it.supplierCode == "SUP-1" }
        // DRAFT 单不计入数量与金额
        assertThat(sup1.supplierName).isEqualTo("供应商-SUP-1")
        assertThat(sup1.purchaseOrderCount).isEqualTo(1)
        assertThat(sup1.totalAmount).isEqualByComparingTo(BigDecimal("20.00"))
        assertThat(sup1.totalQuantity).isEqualTo(2)
        val sup2 = result.first { it.supplierCode == "SUP-2" }
        assertThat(sup2.purchaseOrderCount).isEqualTo(1)
        assertThat(sup2.totalQuantity).isEqualTo(1)
    }

    @Test
    @DisplayName("analyzeBySupplier：供应商已删除时名称回退空串")
    fun shouldFallbackSupplierNameWhenDeleted() {
        `when`(purchaseOrderService.findAll()).thenReturn(
            listOf(po("PO-1", supplierCode = "SUP-GHOST"))
        )
        `when`(supplierService.findByCode("SUP-GHOST")).thenReturn(null)

        val result = service.analyzeBySupplier()

        assertThat(result.single().supplierName).isEmpty()
    }

    @Test
    @DisplayName("analyzeBySku：跨采购单累计并按 HALF_UP 计算均价")
    fun shouldAggregateBySkuWithHalfUpAverage() {
        `when`(purchaseOrderService.findAll()).thenReturn(
            listOf(
                po("PO-1", skuCode = "SKU-1", quantity = 1, unitPrice = "4.00"),
                po("PO-2", skuCode = "SKU-1", quantity = 2, unitPrice = "3.00"),
                po("PO-3", skuCode = "SKU-2", quantity = 5, unitPrice = "2.00", status = PurchaseOrderStatus.DRAFT),
            )
        )

        val result = service.analyzeBySku()

        // DRAFT 单的 SKU-2 被过滤；SKU-1 数量 3、金额 4+6=10，均价 10/3=3.33（HALF_UP）
        assertThat(result).hasSize(1)
        val sku1 = result.single()
        assertThat(sku1.skuCode).isEqualTo("SKU-1")
        assertThat(sku1.purchaseQuantity).isEqualTo(3)
        assertThat(sku1.totalAmount).isEqualByComparingTo(BigDecimal("10.00"))
        assertThat(sku1.avgUnitPrice).isEqualByComparingTo(BigDecimal("3.33"))
    }

    @Test
    @DisplayName("summary：汇总有效金额、单数与活跃供应商数")
    fun shouldSummarize() {
        `when`(purchaseOrderService.findAll()).thenReturn(
            listOf(
                po("PO-1", supplierCode = "SUP-1", quantity = 2, unitPrice = "10.00"),
                po("PO-2", supplierCode = "SUP-1", quantity = 1, unitPrice = "5.00"),
                po("PO-3", supplierCode = "SUP-2", quantity = 1, unitPrice = "7.00"),
                po("PO-4", supplierCode = "SUP-3", quantity = 9, unitPrice = "99.00", status = PurchaseOrderStatus.CANCELLED),
            )
        )

        val summary = service.summary()

        assertThat(summary.totalAmount).isEqualByComparingTo(BigDecimal("32.00"))
        assertThat(summary.totalPurchaseOrderCount).isEqualTo(3)
        assertThat(summary.activeSupplierCount).isEqualTo(2)
    }

    @Test
    @DisplayName("空数据（仅未生效单据）时三个分析均返回空或零值")
    fun shouldReturnEmptyOnNoEffectiveOrders() {
        `when`(purchaseOrderService.findAll()).thenReturn(
            listOf(po("PO-DRAFT", status = PurchaseOrderStatus.DRAFT))
        )

        assertThat(service.analyzeBySupplier()).isEmpty()
        assertThat(service.analyzeBySku()).isEmpty()
        val summary = service.summary()
        assertThat(summary.totalAmount).isEqualByComparingTo(BigDecimal.ZERO)
        assertThat(summary.totalPurchaseOrderCount).isEqualTo(0)
        assertThat(summary.activeSupplierCount).isEqualTo(0)
    }
}
