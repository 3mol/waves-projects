package cc.miaooo.waves.settlement.controller

import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.exception.CommonGlobalExceptionHandler
import cc.miaooo.waves.settlement.service.SettlementItemService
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
class SettlementItemControllerTest {

    @Mock private lateinit var settlementItemService: SettlementItemService

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(SettlementItemController(settlementItemService))
            .setControllerAdvice(CommonGlobalExceptionHandler())
            .build()
    }

    @Test
    fun `by-source with unknown source returns SETTLEMENT_ITEM_NOT_FOUND instead of success with null data`() {
        Mockito.`when`(
            settlementItemService.findBySource(SettlementSourceType.SALES_ORDER, "SO-404")
        ).thenReturn(null)

        mockMvc.perform(
            get("/api/settlement-item/by-source/SALES_ORDER/SO-404").accept(MediaType.APPLICATION_JSON)
        )
            .andExpect(status().isOk) // 系统约定：业务错误仍是 HTTP 200 + code!=200
            .andExpect(jsonPath("$.code").value(BusinessException.SETTLEMENT_ITEM_NOT_FOUND))
            .andExpect(jsonPath("$.message").value("结算明细不存在: sourceType=SALES_ORDER, sourceCode=SO-404"))
    }
}
