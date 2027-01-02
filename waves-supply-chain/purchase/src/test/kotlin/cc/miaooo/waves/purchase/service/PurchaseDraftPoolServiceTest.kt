package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.InventoryClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import cc.miaooo.waves.purchase.config.PurchaseDraftPoolProperties
import cc.miaooo.waves.purchase.dto.AddSkusToDraftPoolRequest
import cc.miaooo.waves.purchase.dto.ConfirmPurchaseDraftItemRequest
import cc.miaooo.waves.purchase.dto.ConfirmPurchaseDraftRequest
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.SkuQuoteItemRequest
import cc.miaooo.waves.purchase.dto.SupplierPriceTierDto
import cc.miaooo.waves.purchase.dto.UpsertSkuSupplierRequest
import cc.miaooo.waves.purchase.entity.PurchaseDraftPoolStatus
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseDraftPoolRepository
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseOrderRepository
import cc.miaooo.waves.purchase.repository.InMemorySkuSupplierRepository
import cc.miaooo.waves.purchase.repository.InMemorySupplierRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal

class PurchaseDraftPoolServiceTest {

    private lateinit var poolRepo: InMemoryPurchaseDraftPoolRepository
    private lateinit var supplierRepo: InMemorySupplierRepository
    private lateinit var bindingRepo: InMemorySkuSupplierRepository
    private lateinit var poRepo: InMemoryPurchaseOrderRepository
    private lateinit var goodsFeignClient: GoodsFeignClient
    private lateinit var inventoryFeignClient: InventoryFeignClient
    private lateinit var supplierService: SupplierService
    private lateinit var skuSupplierService: SkuSupplierService
    private lateinit var purchaseOrderService: PurchaseOrderService
    private lateinit var properties: PurchaseDraftPoolProperties
    private lateinit var service: PurchaseDraftPoolService

    @BeforeEach
    fun setUp() {
        poolRepo = InMemoryPurchaseDraftPoolRepository()
        supplierRepo = InMemorySupplierRepository()
        bindingRepo = InMemorySkuSupplierRepository()
        poRepo = InMemoryPurchaseOrderRepository()
        goodsFeignClient = mock(GoodsFeignClient::class.java)
        inventoryFeignClient = mock(InventoryFeignClient::class.java)
        supplierService = SupplierService(supplierRepo)
        skuSupplierService = SkuSupplierService(bindingRepo, supplierService)
        purchaseOrderService = PurchaseOrderService(poRepo, supplierService, goodsFeignClient)
        properties = PurchaseDraftPoolProperties(stockWarnThreshold = 10)

        service = PurchaseDraftPoolService(
            draftPoolRepository = poolRepo,
            skuSupplierService = skuSupplierService,
            supplierService = supplierService,
            purchaseOrderService = purchaseOrderService,
            inventoryFeignClient = inventoryFeignClient,
            properties = properties,
        )

        supplierService.create(CreateSupplierRequest(code = "SUP-A", name = "供应商A"))
        supplierService.create(CreateSupplierRequest(code = "SUP-B", name = "供应商B"))

        skuSupplierService.upsert(
            UpsertSkuSupplierRequest(
                skuCode = "SKU01",
                supplierCode = "SUP-A",
                unitPrice = BigDecimal("10.00"),
                priceTiers = listOf(
                    SupplierPriceTierDto(minQuantity = 10, maxQuantity = null, price = BigDecimal("8.00")),
                ),
                minOrderQuantity = 2,
                sourceUrl = "https://detail.1688.com/offer/1001.html",
                isDefault = true,
            ),
        )
        skuSupplierService.upsert(
            UpsertSkuSupplierRequest(
                skuCode = "SKU02",
                supplierCode = "SUP-A",
                unitPrice = BigDecimal("20.00"),
                minOrderQuantity = 1,
                isDefault = true,
            ),
        )
        skuSupplierService.upsert(
            UpsertSkuSupplierRequest(
                skuCode = "SKU03",
                supplierCode = "SUP-B",
                unitPrice = BigDecimal("5.00"),
                minOrderQuantity = 1,
                isDefault = true,
            ),
        )

        `when`(goodsFeignClient.listSkus()).thenReturn(
            ResponseDto.success(
                listOf("SKU01", "SKU02", "SKU03").map { SkuClientResponse(skuCode = it) },
            ),
        )

        `when`(inventoryFeignClient.listWarehouses(0, 200)).thenReturn(
            ResponseDto.success(
                PageResponse(
                    content = listOf(
                        WarehouseClientResponse(code = "WH-CN", name = "东莞中心仓"),
                        WarehouseClientResponse(code = "WH-US", name = "美西海外仓"),
                    ),
                    page = 0,
                    size = 200,
                    total = 2,
                ),
            ),
        )
        `when`(inventoryFeignClient.listBySku("SKU01")).thenReturn(ResponseDto.success(emptyList()))
        `when`(inventoryFeignClient.listBySku("SKU02")).thenReturn(ResponseDto.success(emptyList()))
    }

    @Test
    fun `merges multiple sales orders for same supplier and SKU and recalculates tier price`() {
        val r1 = service.addSkusToPool(
            AddSkusToDraftPoolRequest(
                sourceOrderCode = "SO-1001",
                items = listOf(SkuQuoteItemRequest(skuCode = "SKU01", quantity = 6)),
            ),
        )
        assertThat(r1.drafts).hasSize(1)
        assertThat(r1.drafts[0].action).isEqualTo("CREATED")
        val draftCode = r1.drafts[0].draftCode

        val r2 = service.addSkusToPool(
            AddSkusToDraftPoolRequest(
                sourceOrderCode = "SO-1002",
                items = listOf(
                    SkuQuoteItemRequest(skuCode = "SKU01", quantity = 6),
                    SkuQuoteItemRequest(skuCode = "SKU-UNBOUND", quantity = 3),
                ),
            ),
        )
        assertThat(r2.drafts).hasSize(1)
        assertThat(r2.drafts[0].action).isEqualTo("MERGED")
        assertThat(r2.drafts[0].draftCode).isEqualTo(draftCode)
        assertThat(r2.skippedSkuCodes).containsExactly("SKU-UNBOUND")

        val pool = service.getByDraftCode(draftCode)
        assertThat(pool.status).isEqualTo(PurchaseDraftPoolStatus.OPEN)
        assertThat(pool.items).hasSize(1)
        assertThat(pool.items[0].demandQuantity).isEqualTo(12)
        assertThat(pool.items[0].plannedQuantity).isEqualTo(12)
        // 12 >= 10, hit tier price 8.00
        assertThat(pool.items[0].unitPrice).isEqualByComparingTo("8.00")
        assertThat(pool.estimatedTotalAmount).isEqualByComparingTo("96.00")
        assertThat(pool.sources).hasSize(2)
    }

    @Test
    fun `ignores duplicate sales order SKU additions for idempotency`() {
        val request = AddSkusToDraftPoolRequest(
            sourceOrderCode = "SO-DUP",
            items = listOf(SkuQuoteItemRequest(skuCode = "SKU01", quantity = 4)),
        )
        val r1 = service.addSkusToPool(request)
        val r2 = service.addSkusToPool(request)

        assertThat(r1.drafts).hasSize(1)
        assertThat(r2.drafts).isEmpty()
        assertThat(r2.duplicateSkippedSkuCodes).containsExactly("SKU01")

        val pool = service.getByDraftCode(r1.drafts[0].draftCode)
        assertThat(pool.items[0].demandQuantity).isEqualTo(4)
        assertThat(pool.items[0].plannedQuantity).isEqualTo(4)
    }

    @Test
    fun `cancelling sales order subtracts quantity and auto-discards when empty`() {
        val r1 = service.addSkusToPool(
            AddSkusToDraftPoolRequest(
                sourceOrderCode = "SO-C1",
                items = listOf(SkuQuoteItemRequest(skuCode = "SKU01", quantity = 7)),
            ),
        )
        service.addSkusToPool(
            AddSkusToDraftPoolRequest(
                sourceOrderCode = "SO-C2",
                items = listOf(SkuQuoteItemRequest(skuCode = "SKU01", quantity = 5)),
            ),
        )
        val draftCode = r1.drafts[0].draftCode
        assertThat(service.getByDraftCode(draftCode).items[0].unitPrice).isEqualByComparingTo("8.00")

        // 取消 SO-C1 后剩余 5 件，阶梯价回退到 10.00
        service.handleSalesOrderCancelled("SO-C1")
        val afterFirst = service.getByDraftCode(draftCode)
        assertThat(afterFirst.status).isEqualTo(PurchaseDraftPoolStatus.OPEN)
        assertThat(afterFirst.items[0].demandQuantity).isEqualTo(5)
        assertThat(afterFirst.items[0].plannedQuantity).isEqualTo(5)
        assertThat(afterFirst.items[0].unitPrice).isEqualByComparingTo("10.00")

        // 取消 SO-C2 后归零，自动 DISCARDED
        service.handleSalesOrderCancelled("SO-C2")
        val afterSecond = service.getByDraftCode(draftCode)
        assertThat(afterSecond.status).isEqualTo(PurchaseDraftPoolStatus.DISCARDED)
        assertThat(afterSecond.items).isEmpty()
    }

    @Test
    fun `confirmPreview shows every warehouse including zero stock and enforces high stock warning`() {
        `when`(inventoryFeignClient.listBySku("SKU01")).thenReturn(
            ResponseDto.success(
                listOf(
                    InventoryClientResponse(
                        warehouseCode = "WH-CN",
                        skuCode = "SKU01",
                        availableQty = 12,
                        lockedQty = 2,
                        inTransitQty = 5,
                        totalQty = 19,
                    ),
                ),
            ),
        )
        `when`(inventoryFeignClient.listBySku("SKU02")).thenReturn(
            ResponseDto.success(
                listOf(
                    InventoryClientResponse(
                        warehouseCode = "WH-US",
                        skuCode = "SKU02",
                        availableQty = 4,
                        inTransitQty = 0,
                        totalQty = 4,
                    ),
                ),
            ),
        )

        val added = service.addSkusToPool(
            AddSkusToDraftPoolRequest(
                items = listOf(
                    SkuQuoteItemRequest(skuCode = "SKU01", quantity = 3),
                    SkuQuoteItemRequest(skuCode = "SKU02", quantity = 2),
                ),
            ),
        )
        val draftCode = added.drafts.single().draftCode

        val preview = service.confirmPreview(draftCode, respectMoq = true)
        assertThat(preview.stockWarnThreshold).isEqualTo(10)
        assertThat(preview.hasHighStockWarning).isTrue()
        assertThat(preview.highStockSkuCodes).containsExactly("SKU01")

        val sku01Preview = preview.items.first { it.skuCode == "SKU01" }
        assertThat(sku01Preview.totalAvailableQty).isEqualTo(12)
        assertThat(sku01Preview.totalInTransitQty).isEqualTo(5)
        assertThat(sku01Preview.highStockWarning).isTrue()
        assertThat(sku01Preview.warehouses).hasSize(2)
        assertThat(sku01Preview.warehouses.map { it.warehouseCode }).containsExactly("WH-CN", "WH-US")
        assertThat(sku01Preview.warehouses[0].warehouseName).isEqualTo("东莞中心仓")
        assertThat(sku01Preview.warehouses[1].availableQty).isEqualTo(0)

        // 未二次确认时必须拦截（4026）
        val ex = assertThrows(BusinessException::class.java) {
            service.confirmToPurchaseOrder(draftCode, ConfirmPurchaseDraftRequest(confirmHighStock = false))
        }
        assertThat(ex.code).isEqualTo(BusinessException.PURCHASE_DRAFT_HIGH_STOCK_CONFIRM_REQUIRED)
        assertThat(service.getByDraftCode(draftCode).status).isEqualTo(PurchaseDraftPoolStatus.OPEN)

        // 剔除高库存 SKU01 后无需二次确认即可创建正式采购单
        val confirmed = service.confirmToPurchaseOrder(
            draftCode,
            ConfirmPurchaseDraftRequest(
                confirmHighStock = false,
                items = listOf(ConfirmPurchaseDraftItemRequest(skuCode = "SKU02", quantity = 2)),
            ),
        )
        assertThat(confirmed.draft.status).isEqualTo(PurchaseDraftPoolStatus.CONVERTED)
        assertThat(confirmed.purchaseOrder!!.purchaseOrderCode).startsWith("PO-POOL-")
        assertThat(confirmed.purchaseOrder!!.items).hasSize(1)
        assertThat(confirmed.purchaseOrder!!.items[0].skuCode).isEqualTo("SKU02")

        // 转正后再来同供应商需求必须开新 OPEN 单
        val next = service.addSkusToPool(
            AddSkusToDraftPoolRequest(
                sourceOrderCode = "SO-AFTER-CONVERT",
                items = listOf(SkuQuoteItemRequest(skuCode = "SKU01", quantity = 1)),
            ),
        )
        assertThat(next.drafts.single().action).isEqualTo("CREATED")
        assertThat(next.drafts.single().draftCode).isNotEqualTo(draftCode)
    }

    @Test
    fun `respects custom stockWarnThreshold and allows confirmHighStock true`() {
        properties.stockWarnThreshold = 0
        `when`(inventoryFeignClient.listBySku("SKU01")).thenReturn(
            ResponseDto.success(
                listOf(
                    InventoryClientResponse(warehouseCode = "WH-CN", skuCode = "SKU01", availableQty = 1, totalQty = 1),
                ),
            ),
        )
        val added = service.addSkusToPool(
            AddSkusToDraftPoolRequest(
                sourceOrderCode = "SO-TH-1",
                items = listOf(SkuQuoteItemRequest(skuCode = "SKU01", quantity = 1)),
            ),
        )
        val draftCode = added.drafts.single().draftCode

        assertThat(service.stats().stockWarnThreshold).isEqualTo(0)
        assertThat(service.confirmPreview(draftCode).hasHighStockWarning).isTrue()

        val ex = assertThrows(BusinessException::class.java) {
            service.confirmToPurchaseOrder(draftCode, ConfirmPurchaseDraftRequest(confirmHighStock = false))
        }
        assertThat(ex.code).isEqualTo(BusinessException.PURCHASE_DRAFT_HIGH_STOCK_CONFIRM_REQUIRED)

        val confirmed = service.confirmToPurchaseOrder(
            draftCode,
            ConfirmPurchaseDraftRequest(respectMoq = true, confirmHighStock = true),
        )
        assertThat(confirmed.draft.status).isEqualTo(PurchaseDraftPoolStatus.CONVERTED)
        // MOQ = 2, quantity 1 boosted to 2
        assertThat(confirmed.purchaseOrder!!.items[0].quantity).isEqualTo(2)
        assertThat(service.search(PurchaseDraftPoolStatus.CONVERTED, null, "SO-TH-1", PageRequest.of(0, 10)).total)
            .isEqualTo(1)
    }

    @Test
    fun `manual item update, removal, and discard lifecycle`() {
        val added = service.addSkusToPool(
            AddSkusToDraftPoolRequest(items = listOf(SkuQuoteItemRequest(skuCode = "SKU01", quantity = 2))),
        )
        val draftCode = added.drafts.single().draftCode

        val updated = service.updateItemQuantity(draftCode, "SKU01", 10)
        assertThat(updated.items[0].plannedQuantity).isEqualTo(10)
        assertThat(updated.items[0].unitPrice).isEqualByComparingTo("8.00")

        val discarded = service.removeItem(draftCode, "SKU01")
        assertThat(discarded.status).isEqualTo(PurchaseDraftPoolStatus.DISCARDED)

        assertThrows(BusinessException::class.java) {
            service.discard(draftCode, "重复关闭")
        }
    }
}
