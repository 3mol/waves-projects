package cc.miaooo.waves.base.client

import cc.miaooo.waves.base.client.dto.DictOptionClientResponse
import cc.miaooo.waves.base.client.dto.DictValidationClientResponse
import cc.miaooo.waves.base.client.dto.ShopClientResponse
import cc.miaooo.waves.common.enum.SalesPlatform
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam

class BaseClientContractTest {

    private val json = jacksonObjectMapper()

    @Test
    fun verifyDictClientAnnotations() {
        val client = BaseDictFeignClient::class.java.getAnnotation(FeignClient::class.java)
        assertNotNull(client)
        assertEquals("waves-base", client.name)
        assertEquals("baseDictFeignClient", client.contextId)

        val optionsMethod = BaseDictFeignClient::class.java.getDeclaredMethod("listOptions", String::class.java)
        val optionsPath = optionsMethod.getAnnotation(GetMapping::class.java).value.single()
        assertEquals("/api/base/dicts/{typeCode}/options", optionsPath)
        assertEquals("typeCode", optionsMethod.parameters[0].getAnnotation(PathVariable::class.java).value)

        val validateMethod = BaseDictFeignClient::class.java.getDeclaredMethod(
            "validateCodes",
            String::class.java,
            List::class.java,
        )
        val validatePath = validateMethod.getAnnotation(GetMapping::class.java).value.single()
        assertEquals("/api/base/dicts/{typeCode}/validate", validatePath)
        assertEquals("typeCode", validateMethod.parameters[0].getAnnotation(PathVariable::class.java).value)
        assertEquals("codes", validateMethod.parameters[1].getAnnotation(RequestParam::class.java).value)
    }

    @Test
    fun verifyShopClientAnnotations() {
        val client = BaseShopFeignClient::class.java.getAnnotation(FeignClient::class.java)
        assertNotNull(client)
        assertEquals("waves-base", client.name)
        assertEquals("baseShopFeignClient", client.contextId)

        val byCodeMethod = BaseShopFeignClient::class.java.getDeclaredMethod("getByShopCode", String::class.java)
        assertEquals("/api/base/shops/{shopCode}", byCodeMethod.getAnnotation(GetMapping::class.java).value.single())
        assertEquals("shopCode", byCodeMethod.parameters[0].getAnnotation(PathVariable::class.java).value)

        val activeMethod = BaseShopFeignClient::class.java.getDeclaredMethod("listActiveShops")
        assertEquals("/api/base/shops/active", activeMethod.getAnnotation(GetMapping::class.java).value.single())
    }

    @Test
    fun verifyDtoJsonSerialization() {
        val option = DictOptionClientResponse(code = "US", label = "United States")
        val decodedOption = json.readValue(json.writeValueAsString(option), DictOptionClientResponse::class.java)
        assertEquals(option, decodedOption)

        val check = DictValidationClientResponse(
            typeCode = "COUNTRY_CODE",
            valid = false,
            invalidCodes = listOf("ZZ"),
        )
        val decodedCheck = json.readValue(json.writeValueAsString(check), DictValidationClientResponse::class.java)
        assertEquals(check, decodedCheck)
        assertFalse(decodedCheck.valid)

        val shop = ShopClientResponse(
            id = 10L,
            shopCode = "AMZ-US-01",
            shopName = "Amazon US Store",
            salesPlatform = SalesPlatform.AMAZON,
            countryCode = "US",
            status = 1,
        )
        val decodedShop = json.readValue(json.writeValueAsString(shop), ShopClientResponse::class.java)
        assertEquals(shop, decodedShop)
    }
}
