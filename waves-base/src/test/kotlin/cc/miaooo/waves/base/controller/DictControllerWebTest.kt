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
class DictControllerWebTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Test
    fun builtinDictOptionsAndValidateEndpointsWork() {
        mockMvc.perform(get("/api/base/dicts/types"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.content[?(@.code == 'COUNTRY_CODE')]").exists())

        mockMvc.perform(get("/api/base/dicts/COUNTRY_CODE/options"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data[0].code").value("CN"))

        mockMvc.perform(get("/api/base/dicts/COUNTRY_CODE/validate").param("codes", "US,DE"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.valid").value(true))
            .andExpect(jsonPath("$.data.invalidCodes").isEmpty)

        mockMvc.perform(get("/api/base/dicts/COUNTRY_CODE/validate").param("codes", "US,ZZ"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.valid").value(false))
            .andExpect(jsonPath("$.data.invalidCodes[0]").value("ZZ"))
    }

    @Test
    fun createAndUpdateDictTypeAndItemViaHttp() {
        mockMvc.perform(
            post("/api/base/dicts/types")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"code":"web_test_dict","name":"Web测试字典","description":"desc"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.code").value("WEB_TEST_DICT"))

        mockMvc.perform(
            post("/api/base/dicts/WEB_TEST_DICT/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"itemCode":"v1","itemLabel":"版本1","sortOrder":5}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.itemCode").value("V1"))

        mockMvc.perform(
            put("/api/base/dicts/WEB_TEST_DICT/items/V1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"itemLabel":"版本1-改","sortOrder":1,"status":1}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.itemLabel").value("版本1-改"))

        mockMvc.perform(get("/api/base/dicts/WEB_TEST_DICT/items"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data[0].itemLabel").value("版本1-改"))
    }
}
