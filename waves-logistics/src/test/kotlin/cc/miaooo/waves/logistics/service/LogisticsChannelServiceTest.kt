package cc.miaooo.waves.logistics.service

import cc.miaooo.waves.common.enum.ChannelType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.dto.CreateLogisticsChannelRequest
import cc.miaooo.waves.logistics.dto.UpdateLogisticsChannelRequest
import cc.miaooo.waves.logistics.repository.InMemoryLogisticsChannelRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest

@Tag("logistics")
class LogisticsChannelServiceTest {

    private lateinit var repository: InMemoryLogisticsChannelRepository
    private lateinit var service: LogisticsChannelService

    @BeforeEach
    fun setUp() {
        repository = InMemoryLogisticsChannelRepository()
        service = LogisticsChannelService(repository)
    }

    private fun createRequest(
        code: String = "CH-1",
        name: String = "国际小包",
        attributes: List<String> = listOf("BATTERY"),
    ) = CreateLogisticsChannelRequest(
        code = code,
        name = name,
        carrier = "SF",
        type = ChannelType.INTERNATIONAL_PARCEL,
        supportedLogisticsAttributes = attributes,
        enabled = true,
    )

    @Test
    @DisplayName("create：渠道编码重复时被拒绝 6002")
    fun shouldRejectDuplicateCodeOnCreate() {
        service.create(createRequest(code = "CH-1"))

        val e = assertThrows<BusinessException> { service.create(createRequest(code = "CH-1")) }
        assertEquals(BusinessException.CHANNEL_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("create：成功保存并回显全部字段")
    fun shouldCreateChannel() {
        val response = service.create(createRequest())

        assertThat(response.id).isNotNull()
        assertThat(response.code).isEqualTo("CH-1")
        assertThat(response.name).isEqualTo("国际小包")
        assertThat(response.carrier).isEqualTo("SF")
        assertThat(response.type).isEqualTo(ChannelType.INTERNATIONAL_PARCEL)
        assertThat(response.supportedLogisticsAttributes).containsExactly("BATTERY")
        assertThat(response.enabled).isTrue()
        assertThat(service.findByCode("CH-1")).isNotNull
    }

    @Test
    @DisplayName("getByCode：渠道不存在时被拒绝 6001")
    fun shouldRejectUnknownCodeOnGet() {
        val e = assertThrows<BusinessException> { service.getByCode("CH-NOPE") }
        assertEquals(BusinessException.CHANNEL_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("update：渠道不存在时被拒绝 6001")
    fun shouldRejectUpdateUnknownCode() {
        val e = assertThrows<BusinessException> {
            service.update("CH-NOPE", UpdateLogisticsChannelRequest(name = "新名称"))
        }
        assertEquals(BusinessException.CHANNEL_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("update：仅更新提供的字段，未提供字段保持原值")
    fun shouldPartiallyUpdate() {
        service.create(createRequest())

        val response = service.update(
            "CH-1",
            UpdateLogisticsChannelRequest(name = "改名后的渠道", enabled = false),
        )

        assertThat(response.name).isEqualTo("改名后的渠道")
        assertThat(response.enabled).isFalse()
        // 未提供的字段不受影响
        assertThat(response.carrier).isEqualTo("SF")
        assertThat(response.type).isEqualTo(ChannelType.INTERNATIONAL_PARCEL)
        assertThat(response.supportedLogisticsAttributes).containsExactly("BATTERY")
    }

    @Test
    @DisplayName("list：分页返回渠道")
    fun shouldListPaged() {
        service.create(createRequest(code = "CH-1"))
        service.create(createRequest(code = "CH-2"))

        val page = service.list(PageRequest.of(0, 10))

        assertThat(page.total).isEqualTo(2)
        assertThat(page.content.map { it.code }).containsExactlyInAnyOrder("CH-1", "CH-2")
    }
}
