package cc.miaooo.waves.base

import cc.miaooo.waves.base.security.BaseDomainPermission
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@SpringBootTest(
    classes = [WavesBaseApplication::class],
    properties = [
        "waves.auth.enforce=false",
        "waves.auth.permission-report.enabled=false",
    ],
)
@AutoConfigureMockMvc
class WavesBaseFoundationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Test
    fun basePermissionsHaveUniqueCodesAndMetadata() {
        val all = BaseDomainPermission.entries
        assertEquals(6, all.size)
        assertEquals(all.size, all.map { it.code }.toSet().size)
        assertTrue(all.all { it.domain == "base" && it.displayName.isNotBlank() && it.group.isNotBlank() })
    }

    @Test
    fun metaEndpointReturnsServiceCapabilities() {
        mockMvc.perform(get("/api/base/meta"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.service").value("waves-base"))
            .andExpect(jsonPath("$.data.capabilities[0]").value("dict"))
            .andExpect(jsonPath("$.data.capabilities[1]").value("shop"))
            .andExpect(jsonPath("$.data.capabilities[2]").value("exchange-rate"))
    }

    @Test
    fun defaultShopWavesShopIsSeededAndCaseNormalized() {
        mockMvc.perform(get("/api/base/shops/WAVESSHOP"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.shopCode").value("WAVESSHOP"))
            .andExpect(jsonPath("$.data.shopName").value("WavesShop"))
            .andExpect(jsonPath("$.data.salesPlatform").value("INDEPENDENT"))
            .andExpect(jsonPath("$.data.status").value(1))

        mockMvc.perform(get("/api/base/shops/WavesShop"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.shopCode").value("WAVESSHOP"))
    }
}
