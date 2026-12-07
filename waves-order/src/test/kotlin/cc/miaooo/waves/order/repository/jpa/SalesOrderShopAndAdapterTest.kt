package cc.miaooo.waves.order.repository.jpa

import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.order.controller.SalesOrderController
import cc.miaooo.waves.order.dto.SalesOrderResponse
import cc.miaooo.waves.order.entity.SalesOrder
import cc.miaooo.waves.order.service.SalesOrderService
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.SalesPlatform
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.math.BigDecimal

class SalesOrderShopAndAdapterTest {

    @Test
    fun `jpa adapter dispatches all 4 findByFilter combinations`() {
        val inner = mock(JpaSalesOrderRepositoryInner::class.java)
        val adapter = JpaSalesOrderRepositoryAdapter(inner)
        val pageable = PageRequest.of(0, 10)
        val order = SalesOrder().apply {
            salesOrderCode = "SO-1"
            shopCode = "AMZ-US-1"
        }
        val page = PageImpl(listOf(order))

        `when`(inner.findAll(pageable)).thenReturn(page)
        `when`(inner.findByStatusIn(listOf(SalesOrderStatus.PENDING), pageable)).thenReturn(page)
        `when`(inner.findByShopCode("AMZ-US-1", pageable)).thenReturn(page)
        `when`(inner.findByShopCodeAndStatusIn("AMZ-US-1", listOf(SalesOrderStatus.PENDING), pageable)).thenReturn(page)

        assertThat(adapter.findByFilter(null, null, pageable).content).containsExactly(order)
        assertThat(adapter.findByFilter("  ", listOf(SalesOrderStatus.PENDING), pageable).content).containsExactly(order)
        assertThat(adapter.findByFilter("amz-us-1", null, pageable).content).containsExactly(order)
        assertThat(adapter.findByFilter("amz-us-1", listOf(SalesOrderStatus.PENDING), pageable).content).containsExactly(order)
        assertThat(adapter.findByFilter("amz-us-1", emptyList(), pageable).content).isEmpty()

        verify(inner).findAll(pageable)
        verify(inner).findByStatusIn(listOf(SalesOrderStatus.PENDING), pageable)
        verify(inner).findByShopCode("AMZ-US-1", pageable)
        verify(inner).findByShopCodeAndStatusIn("AMZ-US-1", listOf(SalesOrderStatus.PENDING), pageable)
    }

    @Test
    fun `sales order controller forwards shopCode filter`() {
        val service = mock(SalesOrderService::class.java)
        val item = SalesOrderResponse(
            id = 1L,
            salesOrderCode = "SO-1",
            platformOrderNo = "EXT-1",
            shopCode = "AMZ-US-1",
            salesPlatform = SalesPlatform.AMAZON,
            status = SalesOrderStatus.PENDING,
            totalAmount = BigDecimal.TEN,
            items = emptyList(),
        )
        `when`(service.list(PageRequest.of(0, 20), null, "AMZ-US-1"))
            .thenReturn(PageResponse(listOf(item), 1L, 0, 20))

        val mockMvc = MockMvcBuilders.standaloneSetup(SalesOrderController(service)).build()
        mockMvc.perform(get("/api/sales-order").param("shopCode", "AMZ-US-1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.content[0].shopCode").value("AMZ-US-1"))
    }
}
