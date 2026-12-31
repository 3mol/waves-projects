package cc.miaooo.waves.logistics.service

import cc.miaooo.waves.common.enum.ChannelType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.dto.CreateFreightTemplateRequest
import cc.miaooo.waves.logistics.dto.CreateLogisticsChannelRequest
import cc.miaooo.waves.logistics.dto.UpdateFreightTemplateRequest
import cc.miaooo.waves.logistics.repository.InMemoryFreightTemplateRepository
import cc.miaooo.waves.logistics.repository.InMemoryLogisticsChannelRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal

@Tag("logistics")
class FreightTemplateServiceTest {

    private lateinit var templateRepository: InMemoryFreightTemplateRepository
    private lateinit var channelService: LogisticsChannelService
    private lateinit var service: FreightTemplateService

    @BeforeEach
    fun setUp() {
        templateRepository = InMemoryFreightTemplateRepository()
        channelService = LogisticsChannelService(InMemoryLogisticsChannelRepository())
        service = FreightTemplateService(templateRepository, channelService)

        channelService.create(
            CreateLogisticsChannelRequest(
                code = "CH-1",
                name = "国际小包",
                carrier = "SF",
                type = ChannelType.INTERNATIONAL_PARCEL,
            )
        )
    }

    private fun createRequest(
        code: String = "FT-1",
        channelCode: String = "CH-1",
        zone: String = "ZONE-A",
        firstWeight: BigDecimal = BigDecimal.ONE,
        firstWeightPrice: BigDecimal = BigDecimal("10"),
        additionalWeight: BigDecimal = BigDecimal("0.5"),
        additionalWeightPrice: BigDecimal = BigDecimal("3"),
    ) = CreateFreightTemplateRequest(
        code = code,
        channelCode = channelCode,
        destinationZone = zone,
        firstWeight = firstWeight,
        firstWeightPrice = firstWeightPrice,
        additionalWeight = additionalWeight,
        additionalWeightPrice = additionalWeightPrice,
    )

    @Test
    @DisplayName("create：模板编码重复时被拒绝 6010")
    fun shouldRejectDuplicateCodeOnCreate() {
        service.create(createRequest(code = "FT-1"))

        val e = assertThrows<BusinessException> {
            service.create(createRequest(code = "FT-1", zone = "ZONE-B"))
        }
        assertEquals(BusinessException.FREIGHT_TEMPLATE_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("create：渠道不存在时被拒绝 6001")
    fun shouldRejectUnknownChannelOnCreate() {
        val e = assertThrows<BusinessException> { service.create(createRequest(channelCode = "CH-NOPE")) }
        assertEquals(BusinessException.CHANNEL_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("create：同渠道同区域模板重复时被拒绝 6011")
    fun shouldRejectDuplicateChannelZoneOnCreate() {
        service.create(createRequest(zone = "ZONE-A"))

        val e = assertThrows<BusinessException> { service.create(createRequest(code = "FT-2", zone = "ZONE-A")) }
        assertEquals(BusinessException.FREIGHT_ZONE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("create：首重、首重运费、续重单位非正数时被拒绝 6009")
    fun shouldRejectNonPositivePricingParams() {
        assertThrows<BusinessException> {
            service.create(createRequest(firstWeight = BigDecimal.ZERO))
        }.also { assertEquals(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, it.code) }

        assertThrows<BusinessException> {
            service.create(createRequest(firstWeightPrice = BigDecimal.ZERO))
        }.also { assertEquals(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, it.code) }

        assertThrows<BusinessException> {
            service.create(createRequest(additionalWeight = BigDecimal("-0.5")))
        }.also { assertEquals(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, it.code) }
    }

    @Test
    @DisplayName("create：续重运费为负数时被拒绝，为零时合法")
    fun shouldRejectNegativeAdditionalPriceButAllowZero() {
        assertThrows<BusinessException> {
            service.create(createRequest(additionalWeightPrice = BigDecimal("-1")))
        }.also { assertEquals(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, it.code) }

        // 续重运费允许为 0（首重一口价场景）
        val response = service.create(createRequest(additionalWeightPrice = BigDecimal.ZERO))
        assertThat(response.additionalWeightPrice).isEqualByComparingTo(BigDecimal.ZERO)
    }

    @Test
    @DisplayName("create：成功保存并回显计费参数")
    fun shouldCreateTemplate() {
        val response = service.create(createRequest())

        assertThat(response.id).isNotNull()
        assertThat(response.code).isEqualTo("FT-1")
        assertThat(response.channelCode).isEqualTo("CH-1")
        assertThat(response.destinationZone).isEqualTo("ZONE-A")
        assertThat(response.firstWeight).isEqualByComparingTo(BigDecimal.ONE)
        assertThat(response.firstWeightPrice).isEqualByComparingTo(BigDecimal("10"))
        assertThat(response.additionalWeight).isEqualByComparingTo(BigDecimal("0.5"))
        assertThat(response.additionalWeightPrice).isEqualByComparingTo(BigDecimal("3"))
    }

    @Test
    @DisplayName("update：模板不存在时被拒绝 6009")
    fun shouldRejectUpdateUnknownCode() {
        val e = assertThrows<BusinessException> {
            service.update("FT-NOPE", UpdateFreightTemplateRequest(firstWeightPrice = BigDecimal("20")))
        }
        assertEquals(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("update：部分字段更新成功，非法值被拒绝且原值不变")
    fun shouldUpdatePartially() {
        service.create(createRequest())

        val response = service.update("FT-1", UpdateFreightTemplateRequest(firstWeightPrice = BigDecimal("20")))
        assertThat(response.firstWeightPrice).isEqualByComparingTo(BigDecimal("20"))
        // 未提供的字段保持原值
        assertThat(response.firstWeight).isEqualByComparingTo(BigDecimal.ONE)

        assertThrows<BusinessException> {
            service.update("FT-1", UpdateFreightTemplateRequest(firstWeightPrice = BigDecimal.ZERO))
        }.also { assertEquals(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, it.code) }

        // 非法更新被拒绝后原值未被污染
        assertThat(service.getByCode("FT-1").firstWeightPrice).isEqualByComparingTo(BigDecimal("20"))
    }

    @Test
    @DisplayName("getByCode：模板不存在时被拒绝 6009")
    fun shouldRejectUnknownCodeOnGet() {
        val e = assertThrows<BusinessException> { service.getByCode("FT-NOPE") }
        assertEquals(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("listByChannel：仅返回该渠道的模板，list 分页返回全部")
    fun shouldListByChannelAndPaged() {
        service.create(createRequest(code = "FT-1", zone = "ZONE-A"))
        service.create(createRequest(code = "FT-2", zone = "ZONE-B"))

        val ofChannel = service.listByChannel("CH-1")
        assertThat(ofChannel.map { it.code }).containsExactlyInAnyOrder("FT-1", "FT-2")

        val page = service.list(PageRequest.of(0, 10))
        assertThat(page.total).isEqualTo(2)
    }
}
