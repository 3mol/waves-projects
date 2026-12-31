package cc.miaooo.waves.ordersync.document

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.document.entity.ExternalOrderDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductDocument
import cc.miaooo.waves.ordersync.document.repository.jpa.JpaExternalOrderDocumentInner
import cc.miaooo.waves.ordersync.document.repository.jpa.JpaExternalOrderDocumentRepositoryAdapter
import cc.miaooo.waves.ordersync.document.repository.jpa.JpaExternalProductDocumentInner
import cc.miaooo.waves.ordersync.document.repository.jpa.JpaExternalProductDocumentRepositoryAdapter
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.CriteriaQuery
import jakarta.persistence.criteria.Predicate
import jakarta.persistence.criteria.Root
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import java.time.LocalDateTime

@DataJpaTest(
    properties = [
        "spring.profiles.active=jpa-test",
        "spring.datasource.url=jdbc:h2:mem:external-docs;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
    ],
)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class JpaExternalDocumentRepositoriesTest {

    @Autowired
    private lateinit var orderInner: JpaExternalOrderDocumentInner

    @Autowired
    private lateinit var productInner: JpaExternalProductDocumentInner

    @Test
    fun `order document search handles all-null filters, individual filters, ranges, and sorting`() {
        val adapter = JpaExternalOrderDocumentRepositoryAdapter(orderInner)
        val t1 = LocalDateTime.of(2026, 12, 1, 10, 0)
        val t2 = LocalDateTime.of(2026, 12, 2, 10, 0)
        val t3 = LocalDateTime.of(2026, 12, 3, 10, 0)

        adapter.save(orderDoc("MEDUSA", SalesPlatform.INDEPENDENT, DocumentProjectionStatus.PUBLISHED, "ORD-1", t1))
        adapter.save(orderDoc("MEDUSA", SalesPlatform.INDEPENDENT, DocumentProjectionStatus.FAILED, "ORD-2", t2))
        adapter.save(orderDoc("AMAZON", SalesPlatform.AMAZON, DocumentProjectionStatus.RAW_SAVED, "ORD-3", t3))

        val pageable = PageRequest.of(0, 10)
        val all = adapter.search(null, null, null, null, null, null, pageable)
        assertThat(all.content.map { it.externalOrderId }).containsExactly("ORD-3", "ORD-2", "ORD-1")

        assertThat(
            adapter.search(" medusa ", null, null, "  ", null, null, pageable).content.map { it.externalOrderId },
        ).containsExactly("ORD-2", "ORD-1")
        assertThat(
            adapter.search(null, SalesPlatform.AMAZON, null, null, null, null, pageable).content.map { it.externalOrderId },
        ).containsExactly("ORD-3")
        assertThat(
            adapter.search(null, null, DocumentProjectionStatus.FAILED, null, null, null, pageable).content.map { it.externalOrderId },
        ).containsExactly("ORD-2")
        assertThat(
            adapter.search(null, null, null, " ORD-1 ", null, null, pageable).content.map { it.externalOrderId },
        ).containsExactly("ORD-1")
        assertThat(
            adapter.search(null, null, null, null, t2, null, pageable).content.map { it.externalOrderId },
        ).containsExactly("ORD-3", "ORD-2")
        assertThat(
            adapter.search(null, null, null, null, null, t2, pageable).content.map { it.externalOrderId },
        ).containsExactly("ORD-2", "ORD-1")
        assertThat(
            adapter.search("MEDUSA", SalesPlatform.INDEPENDENT, DocumentProjectionStatus.FAILED, "ORD-2", t1, t3, pageable)
                .content.map { it.externalOrderId },
        ).containsExactly("ORD-2")

        val customSorted = adapter.search(null, null, null, null, null, null, PageRequest.of(0, 10, Sort.by(Sort.Order.asc("externalOrderId"))))
        assertThat(customSorted.content.map { it.externalOrderId }).containsExactly("ORD-1", "ORD-2", "ORD-3")

        val unpaged = adapter.search(null, null, null, null, null, null, Pageable.unpaged())
        assertThat(unpaged.content.map { it.externalOrderId }).containsExactly("ORD-3", "ORD-2", "ORD-1")
    }

    @Test
    fun `product document search handles all-null filters, individual filters, ranges, and sorting`() {
        val adapter = JpaExternalProductDocumentRepositoryAdapter(productInner)
        val t1 = LocalDateTime.of(2026, 12, 1, 10, 0)
        val t2 = LocalDateTime.of(2026, 12, 2, 10, 0)
        val t3 = LocalDateTime.of(2026, 12, 3, 10, 0)

        adapter.save(productDoc("MEDUSA", SalesPlatform.INDEPENDENT, DocumentProjectionStatus.PUBLISHED, "PROD-1", t1))
        adapter.save(productDoc("MEDUSA", SalesPlatform.INDEPENDENT, DocumentProjectionStatus.FAILED, "PROD-2", t2))
        adapter.save(productDoc("AMAZON", SalesPlatform.AMAZON, DocumentProjectionStatus.RAW_SAVED, "PROD-3", t3))

        val pageable = PageRequest.of(0, 10)
        val all = adapter.search(null, null, null, null, null, null, pageable)
        assertThat(all.content.map { it.externalProductId }).containsExactly("PROD-3", "PROD-2", "PROD-1")

        assertThat(
            adapter.search(" medusa ", null, null, "  ", null, null, pageable).content.map { it.externalProductId },
        ).containsExactly("PROD-2", "PROD-1")
        assertThat(
            adapter.search(null, SalesPlatform.AMAZON, null, null, null, null, pageable).content.map { it.externalProductId },
        ).containsExactly("PROD-3")
        assertThat(
            adapter.search(null, null, DocumentProjectionStatus.FAILED, null, null, null, pageable).content.map { it.externalProductId },
        ).containsExactly("PROD-2")
        assertThat(
            adapter.search(null, null, null, " PROD-1 ", null, null, pageable).content.map { it.externalProductId },
        ).containsExactly("PROD-1")
        assertThat(
            adapter.search(null, null, null, null, t2, null, pageable).content.map { it.externalProductId },
        ).containsExactly("PROD-3", "PROD-2")
        assertThat(
            adapter.search(null, null, null, null, null, t2, pageable).content.map { it.externalProductId },
        ).containsExactly("PROD-2", "PROD-1")
        assertThat(
            adapter.search("MEDUSA", SalesPlatform.INDEPENDENT, DocumentProjectionStatus.FAILED, "PROD-2", t1, t3, pageable)
                .content.map { it.externalProductId },
        ).containsExactly("PROD-2")

        val customSorted = adapter.search(null, null, null, null, null, null, PageRequest.of(0, 10, Sort.by(Sort.Order.asc("externalProductId"))))
        assertThat(customSorted.content.map { it.externalProductId }).containsExactly("PROD-1", "PROD-2", "PROD-3")

        val unpaged = adapter.search(null, null, null, null, null, null, Pageable.unpaged())
        assertThat(unpaged.content.map { it.externalProductId }).containsExactly("PROD-3", "PROD-2", "PROD-1")
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `all-null filters emit zero predicates so PostgreSQL never sees untyped is-null parameters`() {
        val mockOrderInner = Mockito.mock(JpaExternalOrderDocumentInner::class.java)
        val orderAdapter = JpaExternalOrderDocumentRepositoryAdapter(mockOrderInner)
        Mockito.`when`(
            mockOrderInner.findAll(Mockito.any<Specification<ExternalOrderDocument>>(), Mockito.any<Pageable>()),
        ).thenReturn(PageImpl(emptyList()))

        orderAdapter.search(null, null, null, null, null, null, PageRequest.of(0, 10))
        val orderSpecCaptor = ArgumentCaptor.forClass(Specification::class.java) as ArgumentCaptor<Specification<ExternalOrderDocument>>
        Mockito.verify(mockOrderInner).findAll(orderSpecCaptor.capture(), Mockito.any<Pageable>())

        val orderCb = Mockito.mock(CriteriaBuilder::class.java)
        val orderRoot = Mockito.mock(Root::class.java) as Root<ExternalOrderDocument>
        val orderQuery = Mockito.mock(CriteriaQuery::class.java)
        val conjunction = Mockito.mock(Predicate::class.java)
        Mockito.`when`(orderCb.and()).thenReturn(conjunction)
        assertThat(orderSpecCaptor.value.toPredicate(orderRoot, orderQuery, orderCb)).isSameAs(conjunction)
        Mockito.verify(orderCb).and()
        Mockito.verifyNoMoreInteractions(orderCb)

        val mockProductInner = Mockito.mock(JpaExternalProductDocumentInner::class.java)
        val productAdapter = JpaExternalProductDocumentRepositoryAdapter(mockProductInner)
        Mockito.`when`(
            mockProductInner.findAll(Mockito.any<Specification<ExternalProductDocument>>(), Mockito.any<Pageable>()),
        ).thenReturn(PageImpl(emptyList()))

        productAdapter.search(null, null, null, null, null, null, PageRequest.of(0, 10))
        val productSpecCaptor = ArgumentCaptor.forClass(Specification::class.java) as ArgumentCaptor<Specification<ExternalProductDocument>>
        Mockito.verify(mockProductInner).findAll(productSpecCaptor.capture(), Mockito.any<Pageable>())

        val productCb = Mockito.mock(CriteriaBuilder::class.java)
        val productRoot = Mockito.mock(Root::class.java) as Root<ExternalProductDocument>
        val productQuery = Mockito.mock(CriteriaQuery::class.java)
        Mockito.`when`(productCb.and()).thenReturn(conjunction)
        assertThat(productSpecCaptor.value.toPredicate(productRoot, productQuery, productCb)).isSameAs(conjunction)
        Mockito.verify(productCb).and()
        Mockito.verifyNoMoreInteractions(productCb)
    }

    private fun orderDoc(
        shop: String,
        platform: SalesPlatform,
        status: DocumentProjectionStatus,
        externalId: String,
        fetchedAt: LocalDateTime,
    ): ExternalOrderDocument = ExternalOrderDocument().apply {
        shopCode = shop
        salesPlatform = platform
        adapterName = "TEST"
        externalOrderId = externalId
        rawPayload = "{}"
        payloadHash = "hash-$externalId"
        projectionStatus = status
        firstFetchedAt = fetchedAt
        lastFetchedAt = fetchedAt
    }

    private fun productDoc(
        shop: String,
        platform: SalesPlatform,
        status: DocumentProjectionStatus,
        externalId: String,
        fetchedAt: LocalDateTime,
    ): ExternalProductDocument = ExternalProductDocument().apply {
        shopCode = shop
        salesPlatform = platform
        adapterName = "TEST"
        externalProductId = externalId
        rawPayload = "{}"
        payloadHash = "hash-$externalId"
        projectionStatus = status
        firstFetchedAt = fetchedAt
        lastFetchedAt = fetchedAt
    }
}
