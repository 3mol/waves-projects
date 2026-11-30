package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.dto.CreateDictItemRequest
import cc.miaooo.waves.base.dto.CreateDictTypeRequest
import cc.miaooo.waves.base.dto.UpdateDictItemRequest
import cc.miaooo.waves.base.dto.UpdateDictTypeRequest
import cc.miaooo.waves.base.repository.InMemoryDictItemRepository
import cc.miaooo.waves.base.repository.InMemoryDictTypeRepository
import cc.miaooo.waves.common.exception.BusinessException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest

class DictServiceTest {

    private lateinit var typeRepo: InMemoryDictTypeRepository
    private lateinit var itemRepo: InMemoryDictItemRepository
    private lateinit var seeder: BuiltinDictSeeder
    private lateinit var service: DictService

    @BeforeEach
    fun setUp() {
        typeRepo = InMemoryDictTypeRepository()
        itemRepo = InMemoryDictItemRepository()
        seeder = BuiltinDictSeeder(typeRepo, itemRepo)
        seeder.seedAll()
        service = DictService(typeRepo, itemRepo)
    }

    @Test
    fun builtinSeederPopulatesFourStandardDictionariesIdempotently() {
        seeder.seedAll()
        val page = service.listTypes(PageRequest.of(0, 20))
        assertEquals(4, page.total)
        val codes = page.content.map { it.code }.toSet()
        assertEquals(setOf("COUNTRY_CODE", "WAREHOUSE_REGION", "CURRENCY", "COST_ITEM_TYPE"), codes)
        assertTrue(page.content.all { it.builtIn && it.status == 1 })

        val countryOptions = service.listOptions("country_code")
        assertTrue(countryOptions.any { it.code == "US" && it.label == "美国" })
        assertTrue(countryOptions.any { it.code == "CN" && it.label == "中国" })
    }

    @Test
    fun createUpdateAndSearchCustomDictType() {
        val created = service.createType(
            CreateDictTypeRequest(code = "custom_tag", name = "自定义标签", description = "测试用途"),
        )
        assertEquals("CUSTOM_TAG", created.code)
        assertFalse(created.builtIn)

        val duplicate = assertThrows(BusinessException::class.java) {
            service.createType(CreateDictTypeRequest(code = "CUSTOM_TAG", name = "重复"))
        }
        assertEquals(BusinessException.DICT_TYPE_CODE_DUPLICATE, duplicate.code)

        val updated = service.updateType(
            "custom_tag",
            UpdateDictTypeRequest(name = "自定义标签V2", description = "已停用", status = 0),
        )
        assertEquals("自定义标签V2", updated.name)
        assertEquals(0, updated.status)

        val searched = service.listTypes(PageRequest.of(0, 10), status = 0, keyword = "标签")
        assertEquals(1, searched.total)
        assertEquals("CUSTOM_TAG", searched.content.single().code)
    }

    @Test
    fun builtinDictTypeCannotBeDisabled() {
        val ex = assertThrows(BusinessException::class.java) {
            service.updateType("COUNTRY_CODE", UpdateDictTypeRequest(name = "国家", status = 0))
        }
        assertEquals(BusinessException.DICT_TYPE_BUILT_IN_IMMUTABLE, ex.code)
    }

    @Test
    fun itemCrudOptionsOrderingAndValidation() {
        service.createType(CreateDictTypeRequest(code = "SHIP_MODE", name = "运输方式"))
        service.createItem("SHIP_MODE", CreateDictItemRequest(itemCode = "sea", itemLabel = "海运", sortOrder = 20))
        service.createItem("SHIP_MODE", CreateDictItemRequest(itemCode = "air", itemLabel = "空运", sortOrder = 10))

        val dupEx = assertThrows(BusinessException::class.java) {
            service.createItem("SHIP_MODE", CreateDictItemRequest(itemCode = "AIR", itemLabel = "重复空运"))
        }
        assertEquals(BusinessException.DICT_ITEM_CODE_DUPLICATE, dupEx.code)

        val options = service.listOptions("SHIP_MODE")
        assertEquals(listOf("AIR", "SEA"), options.map { it.code })

        service.updateItem("SHIP_MODE", "SEA", UpdateDictItemRequest(itemLabel = "海运(停用)", sortOrder = 20, status = 0))
        assertEquals(listOf("AIR"), service.listOptions("SHIP_MODE").map { it.code })
        assertEquals(2, service.listItems("SHIP_MODE").size)
        assertEquals(1, service.listItems("SHIP_MODE", status = 0).size)

        val ok = service.validateCodes("SHIP_MODE", listOf("air", "AIR"))
        assertTrue(ok.valid)
        assertTrue(ok.invalidCodes.isEmpty())

        val bad = service.validateCodes("SHIP_MODE", listOf("AIR", "SEA", "RAIL"))
        assertFalse(bad.valid)
        assertEquals(listOf("SEA", "RAIL"), bad.invalidCodes)
    }

    @Test
    fun disabledDictTypeReturnsEmptyOptionsAndInvalidatesAllCodes() {
        service.createType(CreateDictTypeRequest(code = "TEMP_DICT", name = "临时字典"))
        service.createItem("TEMP_DICT", CreateDictItemRequest(itemCode = "A", itemLabel = "项A"))
        service.updateType("TEMP_DICT", UpdateDictTypeRequest(name = "临时字典", status = 0))

        assertTrue(service.listOptions("TEMP_DICT").isEmpty())
        val check = service.validateCodes("TEMP_DICT", listOf("A"))
        assertFalse(check.valid)
        assertEquals(listOf("A"), check.invalidCodes)
    }

    @Test
    fun missingDictTypeOrItemThrowsNotFound() {
        val missingType = assertThrows(BusinessException::class.java) {
            service.getType("NO_SUCH_TYPE")
        }
        assertEquals(BusinessException.DICT_TYPE_NOT_FOUND, missingType.code)

        val missingItem = assertThrows(BusinessException::class.java) {
            service.updateItem("COUNTRY_CODE", "XX", UpdateDictItemRequest(itemLabel = "未知"))
        }
        assertEquals(BusinessException.DICT_ITEM_NOT_FOUND, missingItem.code)
    }
}
