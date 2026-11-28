package cc.miaooo.waves.logistics.service

import cc.miaooo.waves.common.enum.ChannelType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.dto.CalculateFreightRequest
import cc.miaooo.waves.logistics.dto.CreateFreightTemplateRequest
import cc.miaooo.waves.logistics.dto.CreateLogisticsChannelRequest
import cc.miaooo.waves.logistics.repository.InMemoryFreightTemplateRepository
import cc.miaooo.waves.logistics.repository.InMemoryLogisticsChannelRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal

@Tag("logistics")
class FreightCalculationServiceTest {

    private lateinit var channelService: LogisticsChannelService
    private lateinit var templateService: FreightTemplateService
    private lateinit var service: FreightCalculationService

    @BeforeEach
    fun setUp() {
        channelService = LogisticsChannelService(InMemoryLogisticsChannelRepository())
        templateService = FreightTemplateService(InMemoryFreightTemplateRepository(), channelService)
        service = FreightCalculationService(templateService)

        channelService.create(
            CreateLogisticsChannelRequest(
                code = "CH-1",
                name = "国际小包",
                carrier = "SF",
                type = ChannelType.INTERNATIONAL_PARCEL,
            )
        )
        templateService.create(
            CreateFreightTemplateRequest(
                code = "FT-1",
                channelCode = "CH-1",
                destinationZone = "ZONE-A",
                firstWeight = BigDecimal.ONE,
                firstWeightPrice = BigDecimal("10"),
                additionalWeight = BigDecimal("0.5"),
                additionalWeightPrice = BigDecimal("3"),
            )
        )
    }

    private fun request(weight: String, channelCode: String = "CH-1", zone: String = "ZONE-A") =
        CalculateFreightRequest(
            channelCode = channelCode,
            destinationZone = zone,
            weight = BigDecimal(weight),
        )

    @Test
    @DisplayName("calculate：重量为负数时被拒绝 6009")
    fun shouldRejectNegativeWeight() {
        val e = assertThrows<BusinessException> { service.calculate(request("-0.1")) }
        assertEquals(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("calculate：未匹配到模板时被拒绝 6009")
    fun shouldRejectWhenNoTemplate() {
        val e = assertThrows<BusinessException> { service.calculate(request("1", zone = "ZONE-NOPE")) }
        assertEquals(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("calculate：重量恰等于首重时只收首重价")
    fun shouldChargeFirstWeightOnlyAtBoundary() {
        val response = service.calculate(request("1.0"))

        assertThat(response.freight).isEqualByComparingTo(BigDecimal("10"))
        assertThat(response.templateCode).isEqualTo("FT-1")
        assertThat(response.channelCode).isEqualTo("CH-1")
        assertThat(response.destinationZone).isEqualTo("ZONE-A")
    }

    @Test
    @DisplayName("calculate：超首重按整阶续重计费")
    fun shouldChargeWholeAdditionalSteps() {
        // 3.0kg：首重 1kg 收 10，超出 2kg = 4 个 0.5 阶 → 10 + 4×3 = 22
        val response = service.calculate(request("3.0"))

        assertThat(response.freight).isEqualByComparingTo(BigDecimal("22"))
    }

    @Test
    @DisplayName("calculate：超首重非整阶向上取整计费")
    fun shouldCeilPartialStep() {
        // 1.3kg：超出 0.3kg，不足一个 0.5 阶仍按 1 阶 → 10 + 1×3 = 13
        val response = service.calculate(request("1.3"))

        assertThat(response.freight).isEqualByComparingTo(BigDecimal("13"))
    }

    @Test
    @DisplayName("calculate：运费结果按两位小数 HALF_UP 舍入")
    fun shouldRoundToTwoDecimals() {
        channelService.create(
            CreateLogisticsChannelRequest(
                code = "CH-2",
                name = "带零头渠道",
                carrier = "YTO",
                type = ChannelType.DOMESTIC_EXPRESS,
            )
        )
        templateService.create(
            CreateFreightTemplateRequest(
                code = "FT-2",
                channelCode = "CH-2",
                destinationZone = "ZONE-A",
                firstWeight = BigDecimal.ONE,
                firstWeightPrice = BigDecimal("10.004"),
                additionalWeight = BigDecimal("0.5"),
                additionalWeightPrice = BigDecimal("2.004"),
            )
        )

        // 1.5kg：首重 10.004 + 1 阶 2.004 = 12.008 → 两位小数 HALF_UP → 12.01
        val response = service.calculate(request("1.5", channelCode = "CH-2"))

        assertThat(response.freight).isEqualByComparingTo(BigDecimal("12.01"))
        assertThat(response.freight.scale()).isEqualTo(2)
    }
}
