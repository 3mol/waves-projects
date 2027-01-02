package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.event.SourcingDraftImported
import cc.miaooo.waves.common.event.SourcingDraftImportedPayload
import cc.miaooo.waves.common.event.SourcingImportedSkuPayload
import cc.miaooo.waves.common.event.SourcingPriceTierPayload
import cc.miaooo.waves.common.event.SourcingSupplierPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.goods.client.dto.SkuClientResponse
import cc.miaooo.waves.purchase.consumer.SourcingDraftImportedConsumer
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrdersFromSkusRequest
import cc.miaooo.waves.purchase.dto.SkuQuoteBatchRequest
import cc.miaooo.waves.purchase.dto.SkuQuoteItemRequest
import cc.miaooo.waves.purchase.dto.SupplierPriceTierDto
import cc.miaooo.waves.purchase.dto.UpsertSkuSupplierRequest
import cc.miaooo.waves.purchase.entity.SkuSupplier
import cc.miaooo.waves.purchase.repository.InMemoryPurchaseOrderRepository
import cc.miaooo.waves.purchase.repository.InMemorySkuSupplierRepository
import cc.miaooo.waves.purchase.repository.InMemorySupplierRepository
import cc.miaooo.waves.purchase.repository.jpa.JpaSkuSupplierRepositoryAdapter
import cc.miaooo.waves.purchase.repository.jpa.JpaSkuSupplierRepositoryInner
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.jpa.repository.Query
import java.math.BigDecimal

class SkuSupplierAndAutoOrderTest {

    private lateinit var supplierRepo: InMemorySupplierRepository
    private lateinit var skuSupplierRepo: InMemorySkuSupplierRepository
    private lateinit var poRepo: InMemoryPurchaseOrderRepository
    private lateinit var supplierService: SupplierService
    private lateinit var skuSupplierService: SkuSupplierService
    private lateinit var poService: PurchaseOrderService
    private lateinit var autoOrderService: PurchaseAutoOrderService
    private lateinit var consumer: SourcingDraftImportedConsumer

    @BeforeEach
    fun setUp() {
        supplierRepo = InMemorySupplierRepository()
        skuSupplierRepo = InMemorySkuSupplierRepository()
        poRepo = InMemoryPurchaseOrderRepository()
        supplierService = SupplierService(supplierRepo)
        skuSupplierService = SkuSupplierService(skuSupplierRepo, supplierService)
        val goodsClient = mock(GoodsFeignClient::class.java)
        `when`(goodsClient.listSkus()).thenReturn(
            ResponseDto.success(
                listOf(
                    SkuClientResponse(id = 1L, skuCode = "SKU-A", name = "A", price = BigDecimal("10.00")),
                    SkuClientResponse(id = 2L, skuCode = "SKU-B", name = "B", price = BigDecimal("20.00")),
                    SkuClientResponse(id = 3L, skuCode = "SKU-C", name = "C", price = BigDecimal("30.00")),
                ),
            ),
        )
        poService = PurchaseOrderService(poRepo, supplierService, goodsClient)
        autoOrderService = PurchaseAutoOrderService(poService, skuSupplierService)
        consumer = SourcingDraftImportedConsumer(skuSupplierService)
    }

    @Test
    fun `consumer idempotently creates 1688 supplier and sku bindings and respects manual default`() {
        val event = SourcingDraftImported(
            aggregateId = "DRF-1688-1016049101328",
            payload = SourcingDraftImportedPayload(
                draftCode = "DRF-1688-1016049101328",
                sourcePlatform = "1688",
                sourceOfferId = "1016049101328",
                sourceUrl = "https://detail.1688.com/offer/1016049101328.html",
                spuCode = "SPU-PIZZA",
                title = "披萨铲",
                currency = "CNY",
                minOrderQuantity = 5,
                shippingFeeCny = BigDecimal("5.00"),
                supplier = SourcingSupplierPayload(
                    companyName = "揭阳市榕城区霖爵五金厂",
                    memberId = "b2b-22215888740448abea",
                    shopUrl = "https://m.1688.com/winport/b2b-22215888740448abea.html",
                    shipsFrom = "广东揭阳",
                ),
                priceTiers = listOf(
                    SourcingPriceTierPayload(minQuantity = 5, maxQuantity = 49, price = BigDecimal("2.38")),
                    SourcingPriceTierPayload(minQuantity = 50, maxQuantity = null, price = BigDecimal("1.98")),
                ),
                skus = listOf(
                    SourcingImportedSkuPayload(skuCode = "SKU-A", skuName = "长柄", costPriceCny = BigDecimal("2.65")),
                    SourcingImportedSkuPayload(skuCode = "SKU-B", skuName = "短柄", costPriceCny = BigDecimal("2.38")),
                ),
            ),
        )

        // First consume + duplicate replay
        consumer.onSourcingDraftImported(event)
        consumer.onSourcingDraftImported(event)

        assertThat(supplierRepo.findAll()).hasSize(1)
        val sup = supplierRepo.findAll().first()
        assertThat(sup.sourcePlatform).isEqualTo("1688")
        assertThat(sup.shopUrl).contains("b2b-22215888740448abea")

        val bindingsA = skuSupplierService.listBySkuCode("SKU-A")
        assertThat(bindingsA).hasSize(1)
        assertThat(bindingsA[0].isDefault).isTrue()
        assertThat(bindingsA[0].minOrderQuantity).isEqualTo(5)
        assertThat(bindingsA[0].unitPrice).isEqualByComparingTo(BigDecimal("2.65"))
        assertThat(bindingsA[0].priceTiers).hasSize(2)

        // Bind a second supplier manually and make it default
        val altSup = supplierService.create(
            cc.miaooo.waves.purchase.dto.CreateSupplierRequest(code = "SUP-ALT", name = "备选供应商"),
        )
        val altBinding = skuSupplierService.upsert(
            UpsertSkuSupplierRequest(
                skuCode = "SKU-A",
                supplierCode = altSup.code,
                unitPrice = BigDecimal("3.00"),
                isDefault = true,
            ),
        )
        assertThat(altBinding.isDefault).isTrue()
        assertThat(skuSupplierService.listBySkuCode("SKU-A").first { it.supplierCode == sup.code }.isDefault).isFalse()

        // Re-consuming 1688 event does not override manual default
        consumer.onSourcingDraftImported(event)
        assertThat(skuSupplierService.listBySkuCode("SKU-A").first { it.supplierCode == altSup.code }.isDefault).isTrue()
        assertThat(skuSupplierService.listBySkuCode("SKU-A").first { it.supplierCode == sup.code }.isDefault).isFalse()

        // Deleting default promotes remaining enabled binding to default
        skuSupplierService.deleteById(altBinding.id!!)
        assertThat(skuSupplierService.listBySkuCode("SKU-A").first { it.supplierCode == sup.code }.isDefault).isTrue()
    }

    @Test
    fun `quote and createFromSkus group by supplier apply MOQ and tiered pricing and report skipped SKUs`() {
        val sup1 = supplierService.create(
            cc.miaooo.waves.purchase.dto.CreateSupplierRequest(code = "SUP-1", name = "工厂1"),
        )
        val sup2 = supplierService.create(
            cc.miaooo.waves.purchase.dto.CreateSupplierRequest(code = "SUP-2", name = "工厂2"),
        )
        skuSupplierService.upsert(
            UpsertSkuSupplierRequest(
                skuCode = "SKU-A",
                supplierCode = sup1.code,
                unitPrice = BigDecimal("2.65"),
                minOrderQuantity = 10,
                priceTiers = listOf(
                    SupplierPriceTierDto(10, 49, BigDecimal("2.20")),
                    SupplierPriceTierDto(50, null, BigDecimal("1.80")),
                ),
            ),
        )
        skuSupplierService.upsert(
            UpsertSkuSupplierRequest(
                skuCode = "SKU-B",
                supplierCode = sup1.code,
                unitPrice = BigDecimal("5.00"),
                minOrderQuantity = 1,
            ),
        )
        skuSupplierService.upsert(
            UpsertSkuSupplierRequest(
                skuCode = "SKU-C",
                supplierCode = sup2.code,
                unitPrice = BigDecimal("12.00"),
                minOrderQuantity = 2,
            ),
        )

        val quote = skuSupplierService.quote(
            SkuQuoteBatchRequest(
                items = listOf(
                    SkuQuoteItemRequest("SKU-A", quantity = 3),
                    SkuQuoteItemRequest("SKU-UNBOUND", quantity = 1),
                ),
            ),
        )
        assertThat(quote.unboundSkuCodes).containsExactly("SKU-UNBOUND")
        assertThat(quote.items[0].belowMoq).isTrue()
        assertThat(quote.items[0].resolvedUnitPrice).isEqualByComparingTo(BigDecimal("2.65"))

        val created = autoOrderService.createFromSkus(
            CreatePurchaseOrdersFromSkusRequest(
                sourceOrderCode = "SO-001",
                respectMoq = true,
                items = listOf(
                    SkuQuoteItemRequest("SKU-A", quantity = 3), // boosted to MOQ 10 -> tier price 2.20
                    SkuQuoteItemRequest("SKU-B", quantity = 4), // sup1 same PO -> 5.00
                    SkuQuoteItemRequest("SKU-C", quantity = 2), // sup2 separate PO -> 12.00
                    SkuQuoteItemRequest("SKU-UNBOUND", quantity = 1),
                ),
            ),
        )
        assertThat(created.skippedSkuCodes).containsExactly("SKU-UNBOUND")
        assertThat(created.orders).hasSize(2)
        val po1 = created.orders.first { it.supplierCode == "SUP-1" }
        assertThat(po1.items).hasSize(2)
        val itemA = po1.items.first { it.skuCode == "SKU-A" }
        assertThat(itemA.quantity).isEqualTo(10)
        assertThat(itemA.unitPrice).isEqualByComparingTo(BigDecimal("2.20"))
        assertThat(po1.totalAmount).isEqualByComparingTo(BigDecimal("42.00"))

        val po2 = created.orders.first { it.supplierCode == "SUP-2" }
        assertThat(po2.items.single().unitPrice).isEqualByComparingTo(BigDecimal("12.00"))

        // All unbound -> throws SKU_SUPPLIER_NOT_FOUND (4021)
        assertThatThrownBy {
            autoOrderService.createFromSkus(
                CreatePurchaseOrdersFromSkusRequest(items = listOf(SkuQuoteItemRequest("SKU-NONE", 1))),
            )
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SKU_SUPPLIER_NOT_FOUND)
    }

    @Test
    fun `jpa sku supplier repository uses empty string sentinels and normalizes filters`() {
        val method = JpaSkuSupplierRepositoryInner::class.java.getMethod(
            "search",
            String::class.java,
            String::class.java,
            String::class.java,
            org.springframework.data.domain.Pageable::class.java,
        )
        val jpql = method.getAnnotation(Query::class.java).value
        assertThat(jpql)
            .contains(":skuCode = ''")
            .contains(":supplierCode = ''")
            .contains(":keyword = ''")
            .contains("LIKE LOWER(CONCAT('%', :keyword, '%'))")
            .doesNotContain(":keyword IS NULL")

        val inner = mock(JpaSkuSupplierRepositoryInner::class.java)
        val adapter = JpaSkuSupplierRepositoryAdapter(inner)
        val pageable = PageRequest.of(0, 10)
        `when`(inner.search("", "", "", pageable)).thenReturn(PageImpl<SkuSupplier>(emptyList(), pageable, 0L))
        `when`(inner.search("SKU-A", "SUP-1", "1016", pageable)).thenReturn(PageImpl<SkuSupplier>(emptyList(), pageable, 0L))

        adapter.search(null, null, null, pageable)
        adapter.search("", "  ", "   ", pageable)
        adapter.search(" SKU-A ", " SUP-1 ", " 1016 ", pageable)

        verify(inner, times(2)).search("", "", "", pageable)
        verify(inner).search("SKU-A", "SUP-1", "1016", pageable)
    }
}
