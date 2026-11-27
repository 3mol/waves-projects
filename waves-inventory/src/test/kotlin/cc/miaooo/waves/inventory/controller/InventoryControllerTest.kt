package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.enum.InventoryQtyType
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.entity.Inventory
import cc.miaooo.waves.inventory.entity.InventoryTransaction
import cc.miaooo.waves.inventory.service.InventoryService
import cc.miaooo.waves.common.exception.CommonGlobalExceptionHandler
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

@ExtendWith(MockitoExtension::class)
class InventoryControllerTest {

    @Mock private lateinit var inventoryService: InventoryService

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(InventoryController(inventoryService))
            .setControllerAdvice(CommonGlobalExceptionHandler())
            .build()
    }

    @Test
    fun `get by unknown key returns business error INVENTORY_NOT_FOUND instead of success with null data`() {
        Mockito.`when`(inventoryService.find("WH-X", "SKU-X")).thenReturn(null)

        mockMvc.perform(get("/api/inventory/WH-X/SKU-X").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk) // 系统约定：业务错误仍是 HTTP 200 + code!=200
            .andExpect(jsonPath("$.code").value(BusinessException.INVENTORY_NOT_FOUND))
            .andExpect(jsonPath("$.message").value("库存记录不存在: WH=WH-X, SKU=SKU-X"))
            .andExpect(jsonPath("$.data").doesNotExist())
    }

    @Test
    fun `get by existing key returns the inventory record`() {
        Mockito.`when`(inventoryService.find("WH-1", "SKU-1")).thenReturn(
            Inventory().apply {
                warehouseCode = "WH-1"
                skuCode = "SKU-1"
                availableQty = 10
            }
        )

        mockMvc.perform(get("/api/inventory/WH-1/SKU-1").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.availableQty").value(10))
    }

    @Test
    fun `listTransactions forwards warehouseCode, skuCode, and pagination to service`() {
        val pageable = PageRequest.of(1, 10)
        val tx = InventoryTransaction().apply {
            id = 42L
            warehouseCode = "WH-1"
            skuCode = "SKU-1"
            txType = InventoryTxType.PURCHASE_INBOUND
            qtyType = InventoryQtyType.AVAILABLE
            quantity = 100
            balanceBefore = 0
            balanceAfter = 100
            referenceCode = "IB-RO-1"
            referenceType = "RECEIVE_ORDER"
        }
        Mockito.`when`(inventoryService.listTransactions("WH-1", "SKU-1", pageable))
            .thenReturn(PageImpl(listOf(tx), pageable, 11))

        mockMvc.perform(
            get("/api/inventory/transaction?warehouseCode=WH-1&skuCode=SKU-1&page=1&size=10")
                .accept(MediaType.APPLICATION_JSON)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.total").value(11))
            .andExpect(jsonPath("$.data.page").value(1))
            .andExpect(jsonPath("$.data.size").value(10))
            .andExpect(jsonPath("$.data.content.length()").value(1))
            .andExpect(jsonPath("$.data.content[0].warehouseCode").value("WH-1"))
            .andExpect(jsonPath("$.data.content[0].skuCode").value("SKU-1"))
            .andExpect(jsonPath("$.data.content[0].referenceCode").value("IB-RO-1"))

        Mockito.verify(inventoryService).listTransactions("WH-1", "SKU-1", pageable)
    }

    @Test
    fun `listTransactions without filters passes null filters and default page`() {
        val pageable = PageRequest.of(0, 20)
        Mockito.`when`(inventoryService.listTransactions(null, null, pageable))
            .thenReturn(PageImpl(emptyList(), pageable, 0))

        mockMvc.perform(get("/api/inventory/transaction").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.total").value(0))
            .andExpect(jsonPath("$.data.page").value(0))
            .andExpect(jsonPath("$.data.size").value(20))
            .andExpect(jsonPath("$.data.content").isEmpty)

        Mockito.verify(inventoryService).listTransactions(null, null, pageable)
    }
}
