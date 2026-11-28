package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrderRequest
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.PurchaseOrderItemRequest
import cc.miaooo.waves.purchase.dto.UpdatePurchaseOrderRequest
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseOrderRepository
import cc.miaooo.waves.purchase.repository.InMemorySupplierRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal

@Tag("purchase")
@ExtendWith(MockitoExtension::class)
class PurchaseOrderServiceTest {

    @Mock private lateinit var goodsFeignClient: GoodsFeignClient

    private lateinit var service: PurchaseOrderService

    @BeforeEach
    fun setUp() {
        val supplierService = SupplierService(InMemorySupplierRepository())
        supplierService.create(CreateSupplierRequest(code = "SUP-1", name = "供应商一"))
        supplierService.create(CreateSupplierRequest(code = "SUP-2", name = "供应商二"))
        service = PurchaseOrderService(
            InMemoryPurchaseOrderRepository(),
            supplierService,
            goodsFeignClient,
        )
    }

    private fun stubSkus(vararg skuCodes: String) {
        `when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.success(skuCodes.map { SkuClientResponse(skuCode = it) })
        )
    }

    private fun createDraftPo(code: String, supplierCode: String = "SUP-1", skuCode: String = "SKU-1") {
        service.create(
            CreatePurchaseOrderRequest(
                purchaseOrderCode = code,
                supplierCode = supplierCode,
                items = listOf(PurchaseOrderItemRequest(skuCode, 5, BigDecimal("12.00")))
            )
        )
    }

    @Test
    fun `stats counts purchase orders by status and list supports multi-status filtering`() {
        stubSkus("SKU-1")
        createDraftPo("PO-DRAFT")
        createDraftPo("PO-SUB")
        service.submit("PO-SUB")
        createDraftPo("PO-CONF")
        service.submit("PO-CONF")
        service.confirm("PO-CONF")
        createDraftPo("PO-SHIP")
        service.submit("PO-SHIP")
        service.confirm("PO-SHIP")
        service.ship("PO-SHIP")
        createDraftPo("PO-CANC")
        service.cancel("PO-CANC")

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(5)
        assertThat(stats.byStatus[PurchaseOrderStatus.DRAFT.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseOrderStatus.SUBMITTED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseOrderStatus.CONFIRMED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseOrderStatus.SHIPPED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseOrderStatus.CANCELLED.name]).isEqualTo(1)
        assertThat(stats.byStatus[PurchaseOrderStatus.CLOSED.name]).isEqualTo(0)

        val multi = service.list(
            PageRequest.of(0, 10),
            listOf(PurchaseOrderStatus.DRAFT, PurchaseOrderStatus.SUBMITTED),
        )
        assertThat(multi.total).isEqualTo(2)
        assertThat(multi.content.map { it.purchaseOrderCode })
            .containsExactlyInAnyOrder("PO-DRAFT", "PO-SUB")

        val empty = service.list(PageRequest.of(0, 10), emptyList())
        assertThat(empty.total).isEqualTo(5)
    }

    @Test
    fun `updateByCode updates draft order and rejects submitted order`() {
        stubSkus("SKU-1", "SKU-2")
        createDraftPo("PO-EDIT")

        val updated = service.updateByCode(
            "PO-EDIT",
            UpdatePurchaseOrderRequest(
                supplierCode = "SUP-2",
                items = listOf(PurchaseOrderItemRequest("SKU-2", 3, BigDecimal("20.00")))
            )
        )
        assertThat(updated.supplierCode).isEqualTo("SUP-2")
        assertThat(updated.totalAmount).isEqualByComparingTo("60.00")

        service.submit("PO-EDIT")
        val ex = assertThrows(BusinessException::class.java) {
            service.updateByCode(
                "PO-EDIT",
                UpdatePurchaseOrderRequest(
                    supplierCode = "SUP-1",
                    items = listOf(PurchaseOrderItemRequest("SKU-1", 1, BigDecimal("10.00")))
                )
            )
        }
        assertThat(ex.code).isEqualTo(BusinessException.PO_STATUS_INVALID)
    }

    // —— create 校验与状态机补测 ——

    @Test
    @DisplayName("create：采购单编码重复时被拒绝")
    fun shouldRejectDuplicateCodeOnCreate() {
        stubSkus("SKU-1")
        createDraftPo("PO-DUP")

        val e = assertThrows(BusinessException::class.java) { createDraftPo("PO-DUP") }
        assertThat(e.code).isEqualTo(BusinessException.PO_CODE_DUPLICATE)
    }

    @Test
    @DisplayName("create：供应商不存在时被拒绝")
    fun shouldRejectUnknownSupplierOnCreate() {
        // 供应商校验先于 SKU 校验，无需 stub goodsFeignClient（严格桩下多余 stub 会报错）
        val e = assertThrows(BusinessException::class.java) { createDraftPo("PO-X", supplierCode = "SUP-NOPE") }
        assertThat(e.code).isEqualTo(BusinessException.SUPPLIER_NOT_FOUND)
    }

    @Test
    @DisplayName("create：SKU 不存在时被拒绝")
    fun shouldRejectUnknownSkuOnCreate() {
        stubSkus("SKU-OTHER")

        val e = assertThrows(BusinessException::class.java) { createDraftPo("PO-X") }
        assertThat(e.code).isEqualTo(BusinessException.GOODS_NOT_FOUND)
    }

    @Test
    @DisplayName("getByCode：采购单不存在时被拒绝")
    fun shouldRejectUnknownCodeOnGet() {
        val e = assertThrows(BusinessException::class.java) { service.getByCode("PO-NOPE") }
        assertThat(e.code).isEqualTo(BusinessException.PO_NOT_FOUND)
    }

    @Test
    @DisplayName("submit/confirm/ship：前置状态不满足时被拒绝")
    fun shouldRejectInvalidStatusTransitions() {
        stubSkus("SKU-1")
        createDraftPo("PO-T")

        // DRAFT 直接 confirm 被拒（须先 submit）
        assertThrows(BusinessException::class.java) { service.confirm("PO-T") }
            .also { assertThat(it.code).isEqualTo(BusinessException.PO_STATUS_INVALID) }

        service.submit("PO-T")

        // SUBMITTED 直接 ship 被拒（须先 confirm）
        assertThrows(BusinessException::class.java) { service.ship("PO-T") }
            .also { assertThat(it.code).isEqualTo(BusinessException.PO_STATUS_INVALID) }

        service.confirm("PO-T")

        // CONFIRMED 再 submit 被拒（不可回退）
        assertThrows(BusinessException::class.java) { service.submit("PO-T") }
            .also { assertThat(it.code).isEqualTo(BusinessException.PO_STATUS_INVALID) }
    }

    @Test
    @DisplayName("cancel：草稿与已提交可取消，已确认后被拒绝")
    fun shouldCancelOnlyDraftOrSubmitted() {
        stubSkus("SKU-1")
        createDraftPo("PO-C1")
        service.cancel("PO-C1")
        assertThat(service.getByCode("PO-C1").status).isEqualTo(PurchaseOrderStatus.CANCELLED)

        createDraftPo("PO-C2")
        service.submit("PO-C2")
        service.cancel("PO-C2")
        assertThat(service.getByCode("PO-C2").status).isEqualTo(PurchaseOrderStatus.CANCELLED)

        createDraftPo("PO-C3")
        service.submit("PO-C3")
        service.confirm("PO-C3")
        assertThrows(BusinessException::class.java) { service.cancel("PO-C3") }
            .also { assertThat(it.code).isEqualTo(BusinessException.PO_STATUS_INVALID) }
    }
}
