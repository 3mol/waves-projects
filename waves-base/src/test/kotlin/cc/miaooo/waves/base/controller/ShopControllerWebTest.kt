package cc.miaooo.waves.base.controller

import cc.miaooo.waves.base.WavesBaseApplication
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.ShopSecretConfigChanged
import cc.miaooo.waves.common.secret.MedusaPlatformSecret
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.reset
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.context.bean.override.mockito.MockitoBean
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

    @MockitoBean
    private lateinit var eventPublisher: EventPublisher

    @BeforeEach
    fun setUp() {
        reset(eventPublisher)
    }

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
            .andExpect(jsonPath("$.data.secretConfig.authorized").value(false))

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

    @Test
    fun shopSecretConfigEndpointsMaskExternallyAndPublishKafkaEvents() {
        val rawKey = "sk_medusa_web_secret_998877"
        mockMvc.perform(
            post("/api/base/shops")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "shopCode": "MEDUSA-WEB-01",
                      "shopName": "Medusa Web 店",
                      "salesPlatform": "INDEPENDENT",
                      "secretConfig": {
                        "authorized": true,
                        "secret": {
                          "type": "MEDUSA",
                          "secretApiKey": "$rawKey",
                          "baseUrl": "http://localhost:9000"
                        }
                      }
                    }
                    """.trimIndent(),
                ),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.secretConfig.authorized").value(true))
            .andExpect(jsonPath("$.data.secretConfig.secret.type").value("MEDUSA"))
            .andExpect(jsonPath("$.data.secretConfig.secret.secretApiKey").value("sk_m****8877"))

        mockMvc.perform(
            put("/api/base/shops/MEDUSA-WEB-01/secret-config")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "authorized": false,
                      "secret": {
                        "type": "MEDUSA",
                        "secretApiKey": "sk_m****8877",
                        "baseUrl": "http://localhost:9001"
                      }
                    }
                    """.trimIndent(),
                ),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.secretConfig.authorized").value(false))
            .andExpect(jsonPath("$.data.secretConfig.secret.secretApiKey").value("sk_m****8877"))
            .andExpect(jsonPath("$.data.secretConfig.secret.baseUrl").value("http://localhost:9001"))

        val captor = ArgumentCaptor.forClass(DomainEvent::class.java)
        val dummyEvent = ShopSecretConfigChanged(
            aggregateId = "dummy",
            payload = cc.miaooo.waves.common.event.ShopSecretConfigChangedPayload(
                shopCode = "DUMMY",
                shopName = "dummy",
                salesPlatform = cc.miaooo.waves.common.enum.SalesPlatform.INDEPENDENT,
                status = 1,
            ),
        )
        verify(eventPublisher, times(2)).publish(captor.capture() ?: dummyEvent)
        val events = captor.allValues.filterIsInstance<ShopSecretConfigChanged>()
        assertThat(events).hasSize(2)
        assertThat(events[0].payload.secretConfig.authorized).isTrue()
        assertThat((events[0].payload.secretConfig.secret as MedusaPlatformSecret).secretApiKey).isEqualTo(rawKey)
        assertThat(events[1].payload.secretConfig.authorized).isFalse()
        assertThat((events[1].payload.secretConfig.secret as MedusaPlatformSecret).secretApiKey).isEqualTo(rawKey)
        assertThat((events[1].payload.secretConfig.secret as MedusaPlatformSecret).baseUrl).isEqualTo("http://localhost:9001")
    }
}
