package cc.miaooo.waves.ordersync.document

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.document.dto.BatchReplayRequest
import cc.miaooo.waves.ordersync.document.dto.ExternalOrderDocumentResponse
import cc.miaooo.waves.ordersync.document.dto.ExternalProductDocumentResponse
import cc.miaooo.waves.ordersync.document.dto.ReplayRequest
import cc.miaooo.waves.ordersync.document.dto.ReplayResultResponse
import cc.miaooo.waves.ordersync.document.entity.ExternalOrderDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductSkuIndex
import cc.miaooo.waves.ordersync.document.repository.jpa.JpaExternalOrderDocumentInner
import cc.miaooo.waves.ordersync.document.repository.jpa.JpaExternalOrderDocumentRepositoryAdapter
import cc.miaooo.waves.ordersync.document.repository.jpa.JpaExternalProductDocumentInner
import cc.miaooo.waves.ordersync.document.repository.jpa.JpaExternalProductDocumentRepositoryAdapter
import cc.miaooo.waves.ordersync.document.repository.jpa.JpaExternalProductSkuIndexInner
import cc.miaooo.waves.ordersync.document.repository.jpa.JpaExternalProductSkuIndexRepositoryAdapter
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.CriteriaQuery
import jakarta.persistence.criteria.Path
import jakarta.persistence.criteria.Predicate
import jakarta.persistence.criteria.Root
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import java.time.LocalDateTime
import java.util.Optional

class ExternalDocumentControllerAndRepoTest {

    @Test
    fun `controller delegates all document list get and replay endpoints`() {
        val orderSvc = Mockito.mock(OrderDocumentSyncService::class.java)
        val prodSvc = Mockito.mock(ProductSyncService::class.java)
        val controller = ExternalDocumentController(orderSvc, prodSvc)
        val now = LocalDateTime.of(2026, 12, 26, 8, 0)
        val orderResp = ExternalOrderDocumentResponse(1L, "MEDUSA", SalesPlatform.INDEPENDENT, "M", "ord_1", null, null, "{}", "h", DocumentProjectionStatus.PUBLISHED, 1, "MEDUSA-ord_1", "evt", 0, null, null, now, now)
        val prodResp = ExternalProductDocumentResponse(2L, "MEDUSA", SalesPlatform.INDEPENDENT, "M", "prod_1", null, "{}", "h", DocumentProjectionStatus.PUBLISHED, 1, 1, 0, null, null, now, now)
        val replayRes = ReplayResultResponse(1, 1, 0, 0)

        val orderPage = PageResponse(content = listOf(orderResp), total = 1L, page = 0, size = 20)
        val prodPage = PageResponse(content = listOf(prodResp), total = 1L, page = 0, size = 20)
        Mockito.`when`(orderSvc.list(null, null, null, null, null, null, PageRequest.of(0, 20))).thenReturn(orderPage)
        Mockito.`when`(prodSvc.list(null, null, null, null, null, null, PageRequest.of(0, 20))).thenReturn(prodPage)
        Mockito.`when`(orderSvc.getById(1L)).thenReturn(orderResp)
        Mockito.`when`(orderSvc.replayById(1L, false)).thenReturn(orderResp)
        Mockito.`when`(orderSvc.replayBatch(BatchReplayRequest())).thenReturn(replayRes)
        Mockito.`when`(prodSvc.getById(2L)).thenReturn(prodResp)
        Mockito.`when`(prodSvc.replayById(2L, true)).thenReturn(prodResp)
        Mockito.`when`(prodSvc.replayBatch(BatchReplayRequest())).thenReturn(replayRes)

        assertThat(controller.listExternalOrders().data?.total).isEqualTo(1L)
        assertThat(controller.listExternalProducts().data?.total).isEqualTo(1L)
        assertThat(controller.getExternalOrder(1L).data?.externalOrderId).isEqualTo("ord_1")
        assertThat(controller.replayExternalOrder(1L, ReplayRequest(false)).data?.id).isEqualTo(1L)
        assertThat(controller.replayExternalOrdersBatch(BatchReplayRequest()).data?.published).isEqualTo(1)
        assertThat(controller.getExternalProduct(2L).data?.externalProductId).isEqualTo("prod_1")
        assertThat(controller.replayExternalProduct(2L, null).data?.id).isEqualTo(2L)
        assertThat(controller.replayExternalProductsBatch(BatchReplayRequest()).data?.published).isEqualTo(1)
    }

    @Test
    fun `jpa repository adapters delegate CRUD and search cleanly`() {
        val pageable = PageRequest.of(0, 10)
        val orderInner = Mockito.mock(JpaExternalOrderDocumentInner::class.java)
        val orderAdapter = JpaExternalOrderDocumentRepositoryAdapter(orderInner)
        val oDoc = ExternalOrderDocument().apply { id = 1L; shopCode = "MEDUSA"; externalOrderId = "ord_1" }
        Mockito.`when`(orderInner.save(oDoc)).thenReturn(oDoc)
        Mockito.`when`(orderInner.findById(1L)).thenReturn(Optional.of(oDoc))
        Mockito.`when`(orderInner.findAll()).thenReturn(listOf(oDoc))
        Mockito.`when`(orderInner.findAll(pageable)).thenReturn(PageImpl(listOf(oDoc), pageable, 1))
        Mockito.`when`(orderInner.existsById(1L)).thenReturn(true)
        Mockito.`when`(orderInner.findByShopCodeAndExternalOrderId("MEDUSA", "ord_1")).thenReturn(oDoc)
        Mockito.`when`(
            orderInner.findAll(
                Mockito.any<Specification<ExternalOrderDocument>>(),
                Mockito.any<Pageable>(),
            ),
        ).thenReturn(PageImpl(listOf(oDoc), pageable, 1))

        assertThat(orderAdapter.save(oDoc)).isSameAs(oDoc)
        assertThat(orderAdapter.findById(1L)).isSameAs(oDoc)
        assertThat(orderAdapter.findAll()).containsExactly(oDoc)
        assertThat(orderAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(orderAdapter.findByShopCodeAndExternalOrderId("medusa", "ord_1")).isSameAs(oDoc)
        assertThat(orderAdapter.search(" medusa ", null, null, " ", null, null, pageable).totalElements).isEqualTo(1)
        val orderSpecCaptor = ArgumentCaptor.forClass(Specification::class.java) as ArgumentCaptor<Specification<ExternalOrderDocument>>
        val orderPageCaptor = ArgumentCaptor.forClass(Pageable::class.java)
        Mockito.verify(orderInner).findAll(orderSpecCaptor.capture(), orderPageCaptor.capture())
        assertThat(orderPageCaptor.value.sort).isEqualTo(
            Sort.by(Sort.Order.desc("lastFetchedAt"), Sort.Order.desc("id")),
        )
        assertThat(orderAdapter.deleteById(1L)).isTrue()

        val prodInner = Mockito.mock(JpaExternalProductDocumentInner::class.java)
        val prodAdapter = JpaExternalProductDocumentRepositoryAdapter(prodInner)
        val pDoc = ExternalProductDocument().apply { id = 2L; shopCode = "MEDUSA"; externalProductId = "prod_1" }
        Mockito.`when`(prodInner.save(pDoc)).thenReturn(pDoc)
        Mockito.`when`(prodInner.findById(2L)).thenReturn(Optional.of(pDoc))
        Mockito.`when`(prodInner.findAll()).thenReturn(listOf(pDoc))
        Mockito.`when`(prodInner.findAll(pageable)).thenReturn(PageImpl(listOf(pDoc), pageable, 1))
        Mockito.`when`(prodInner.existsById(2L)).thenReturn(false)
        Mockito.`when`(prodInner.findByShopCodeAndExternalProductId("MEDUSA", "prod_1")).thenReturn(pDoc)
        Mockito.`when`(
            prodInner.findAll(
                Mockito.any<Specification<ExternalProductDocument>>(),
                Mockito.any<Pageable>(),
            ),
        ).thenReturn(PageImpl(listOf(pDoc), pageable, 1))

        assertThat(prodAdapter.save(pDoc)).isSameAs(pDoc)
        assertThat(prodAdapter.findById(2L)).isSameAs(pDoc)
        assertThat(prodAdapter.findAll()).containsExactly(pDoc)
        assertThat(prodAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(prodAdapter.findByShopCodeAndExternalProductId("medusa", "prod_1")).isSameAs(pDoc)
        assertThat(prodAdapter.search(" medusa ", null, null, " ", null, null, pageable).totalElements).isEqualTo(1)
        assertThat(prodAdapter.deleteById(2L)).isFalse()

        val skuInner = Mockito.mock(JpaExternalProductSkuIndexInner::class.java)
        val skuAdapter = JpaExternalProductSkuIndexRepositoryAdapter(skuInner)
        val idx = ExternalProductSkuIndex().apply { id = 3L; shopCode = "MEDUSA"; platformSku = "SKU-1" }
        Mockito.`when`(skuInner.save(idx)).thenReturn(idx)
        Mockito.`when`(skuInner.findById(3L)).thenReturn(Optional.of(idx))
        Mockito.`when`(skuInner.findAll()).thenReturn(listOf(idx))
        Mockito.`when`(skuInner.findAll(pageable)).thenReturn(PageImpl(listOf(idx), pageable, 1))
        Mockito.`when`(skuInner.existsById(3L)).thenReturn(true)
        Mockito.`when`(skuInner.findByShopCodeAndPlatformSku("MEDUSA", "SKU-1")).thenReturn(idx)

        assertThat(skuAdapter.save(idx)).isSameAs(idx)
        assertThat(skuAdapter.findById(3L)).isSameAs(idx)
        assertThat(skuAdapter.findAll()).containsExactly(idx)
        assertThat(skuAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(skuAdapter.findByShopCodeAndPlatformSku("medusa", "SKU-1")).isSameAs(idx)
        assertThat(skuAdapter.deleteById(3L)).isTrue()
    }
}
