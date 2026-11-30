package cc.miaooo.waves.base.controller

import cc.miaooo.waves.base.WavesBaseApplication
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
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
class ShopControllerWebTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Test
    fun shopLifecycleViaHttpEndpointsWorks() {
        mockMvc.perform(
            post("/api/base/shops")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"shopCode":"amz-web-01","shopName":"Web测试店","salesPlatform":"AMAZON","countryCode":"US"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.shopCode").value("AMZ-WEB-01"))

        mockMvc.perform(get("/api/base/shops/AMZ-WEB-01"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.shopName").value("Web测试店"))

        mockMvc.perform(get("/api/base/shops/active"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data[?(@.shopCode == 'AMZ-WEB-01')]").exists())

        mockMvc.perform(
            put("/api/base/shops/AMZ-WEB-01")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"shopName":"Web测试店V2","salesPlatform":"AMAZON","countryCode":"GB","status":1}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.countryCode").value("GB"))

        mockMvc.perform(get("/api/base/shops").param("salesPlatform", "AMAZON"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.content[?(@.shopCode == 'AMZ-WEB-01')]").exists())
    }
}
