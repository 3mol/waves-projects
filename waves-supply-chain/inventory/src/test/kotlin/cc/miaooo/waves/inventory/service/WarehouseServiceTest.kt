package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.WarehouseType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.UpdateWarehouseRequest
import cc.miaooo.waves.inventory.repository.InMemoryWarehouseRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest

class WarehouseServiceTest {

    private lateinit var service: WarehouseService

    @BeforeEach
    fun setUp() {
        service = WarehouseService(InMemoryWarehouseRepository())
    }

    @Test
    fun `create rejects duplicate code and updateByCode modifies fields and status`() {
        val created = service.create(
            CreateWarehouseRequest(
                code = "WH-SZ-1",
                name = "深圳主仓",
                address = "宝安区",
                type = WarehouseType.SELF_OWNED,
            )
        )
        assertThat(created.status).isEqualTo(1)

        val dupEx = assertThrows(BusinessException::class.java) {
            service.create(CreateWarehouseRequest(code = "WH-SZ-1", name = "重复"))
        }
        assertThat(dupEx.code).isEqualTo(BusinessException.WAREHOUSE_CODE_DUPLICATE)

        val updated = service.updateByCode(
            "WH-SZ-1",
            UpdateWarehouseRequest(
                name = "深圳保税仓",
                address = "前海",
                type = WarehouseType.THIRD_PARTY,
                status = 0,
            ),
        )
        assertThat(updated.name).isEqualTo("深圳保税仓")
        assertThat(updated.type).isEqualTo(WarehouseType.THIRD_PARTY)
        assertThat(updated.status).isEqualTo(0)
    }

    @Test
    fun `list supports filtering by warehouse type`() {
        service.create(CreateWarehouseRequest(code = "WH-1", name = "自营仓", type = WarehouseType.SELF_OWNED))
        service.create(CreateWarehouseRequest(code = "WH-2", name = "海外仓", type = WarehouseType.OVERSEAS))
        service.create(CreateWarehouseRequest(code = "WH-3", name = "退货仓", type = WarehouseType.RETURN))

        assertThat(service.list(PageRequest.of(0, 20), null).total).isEqualTo(3)
        val overseas = service.list(PageRequest.of(0, 20), WarehouseType.OVERSEAS)
        assertThat(overseas.total).isEqualTo(1)
        assertThat(overseas.content.single().code).isEqualTo("WH-2")
    }
}
