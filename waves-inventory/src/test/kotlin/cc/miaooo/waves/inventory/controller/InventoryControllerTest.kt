package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.entity.Inventory
import cc.miaooo.waves.inventory.service.InventoryService
import cc.miaooo.waves.common.exception.CommonGlobalExceptionHandler
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.junit.jupiter.MockitoExtension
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
}
