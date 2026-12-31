package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.client.LogisticsFeignClient
import cc.miaooo.waves.order.dto.CreatePackageRequest
import cc.miaooo.waves.order.dto.PackageItemRequest
import cc.miaooo.waves.order.entity.FulfillmentItem
import cc.miaooo.waves.order.entity.FulfillmentOrder
import cc.miaooo.waves.order.repository.InMemoryPackageRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension

/**
 * #23 验收：累计打包量并发——两个并发 Package.create 不超履约量（与履约单创建同模式）。
 */
@ExtendWith(MockitoExtension::class)
class PackageConcurrencyTest {

    @Mock private lateinit var fulfillmentOrderService: FulfillmentOrderService
    @Mock private lateinit var logisticsFeignClient: LogisticsFeignClient

    private lateinit var repository: InMemoryPackageRepository
    private lateinit var service: PackageService

    @BeforeEach
    fun setUp() {
        repository = InMemoryPackageRepository()
        service = PackageService(repository, fulfillmentOrderService, logisticsFeignClient)

        val f = FulfillmentOrder().apply {
            fulfillmentOrderCode = "F-1"
            salesOrderCode = "SO-1"
            warehouseCode = "WH-1"
            status = FulfillmentStatus.PENDING
            items = mutableListOf(FulfillmentItem("SKU-1", 10))
        }
        `when`(fulfillmentOrderService.findByCode("F-1")).thenReturn(f)
    }

    private fun request(code: String, qty: Int) = CreatePackageRequest(
        packageCode = code,
        fulfillmentOrderCode = "F-1",
        items = listOf(PackageItemRequest("SKU-1", qty))
    )

    @Test
    fun `two concurrent creates against a qty-10 fulfillment cannot over-pack`() {
        val outcomes = runConcurrently(
            listOf(
                { service.create(request("PKG-A", 8)) },
                { service.create(request("PKG-B", 8)) },
            )
        )

        val successes = outcomes.count { it == null }
        val qtyErrors = outcomes.filterIsInstance<BusinessException>()
            .filter { it.code == BusinessException.PACKAGE_QTY_EXCEED }

        assertThat(successes).isEqualTo(1)
        assertThat(qtyErrors).hasSize(1)

        val totalPacked = repository.listByFulfillmentCode("F-1")
            .flatMap { it.items }
            .sumOf { it.quantity }
        assertThat(totalPacked).isLessThanOrEqualTo(10)
    }

    @Test
    fun `two concurrent creates with the same code yield exactly one package`() {
        val outcomes = runConcurrently(
            listOf(
                { service.create(request("PKG-DUP", 5)) },
                { service.create(request("PKG-DUP", 5)) },
            )
        )

        val successes = outcomes.count { it == null }
        val duplicateErrors = outcomes.filterIsInstance<BusinessException>()
            .filter { it.code == BusinessException.PACKAGE_CODE_DUPLICATE }

        assertThat(successes).isEqualTo(1)
        assertThat(duplicateErrors).hasSize(1)
        assertThat(repository.findAll()).hasSize(1)
    }
}
