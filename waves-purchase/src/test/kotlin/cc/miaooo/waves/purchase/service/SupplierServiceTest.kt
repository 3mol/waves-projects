package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.UpdateSupplierRequest
import cc.miaooo.waves.purchase.repository.InMemorySupplierRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.data.domain.PageRequest

@Tag("purchase")
class SupplierServiceTest {

    private lateinit var service: SupplierService

    @BeforeEach
    fun setUp() {
        service = SupplierService(InMemorySupplierRepository())
    }

    @Test
    @DisplayName("create：供应商编码重复时被拒绝")
    fun shouldRejectDuplicateCodeOnCreate() {
        service.create(CreateSupplierRequest(code = "SUP-1", name = "供应商一"))

        val e = assertThrows<BusinessException> { service.create(CreateSupplierRequest(code = "SUP-1", name = "重复")) }
        assertEquals(BusinessException.SUPPLIER_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("create：成功保存且默认启用状态")
    fun shouldCreateWithDefaultEnabled() {
        val response = service.create(
            CreateSupplierRequest(code = "SUP-1", name = "供应商一", contactName = "张三", contactPhone = "13800000000")
        )

        assertThat(response.id).isNotNull()
        assertThat(response.code).isEqualTo("SUP-1")
        assertThat(response.status).isEqualTo(1)
        assertThat(response.contactName).isEqualTo("张三")
    }

    @Test
    @DisplayName("getByCode：供应商不存在时被拒绝")
    fun shouldRejectUnknownCodeOnGet() {
        val e = assertThrows<BusinessException> { service.getByCode("SUP-NOPE") }
        assertEquals(BusinessException.SUPPLIER_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateByCode：供应商不存在时被拒绝")
    fun shouldRejectUpdateUnknownCode() {
        val e = assertThrows<BusinessException> {
            service.updateByCode("SUP-NOPE", UpdateSupplierRequest(name = "x"))
        }
        assertEquals(BusinessException.SUPPLIER_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("updateByCode：成功更新联系信息")
    fun shouldUpdateContactInfo() {
        service.create(CreateSupplierRequest(code = "SUP-1", name = "供应商一"))

        val response = service.updateByCode(
            "SUP-1",
            UpdateSupplierRequest(name = "改名供应商", contactName = "李四", contactPhone = "13900000000", status = 0),
        )

        assertThat(response.name).isEqualTo("改名供应商")
        assertThat(response.contactName).isEqualTo("李四")
        assertThat(response.status).isEqualTo(0)
    }

    @Test
    @DisplayName("list：分页返回供应商")
    fun shouldListPaged() {
        service.create(CreateSupplierRequest(code = "SUP-1", name = "供应商一"))
        service.create(CreateSupplierRequest(code = "SUP-2", name = "供应商二"))

        val page = service.list(PageRequest.of(0, 10))

        assertThat(page.total).isEqualTo(2)
        assertThat(page.content.map { it.code }).containsExactlyInAnyOrder("SUP-1", "SUP-2")
    }
}
