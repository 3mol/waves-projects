package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.base.client.BaseDictFeignClient
import cc.miaooo.waves.base.client.BaseShopFeignClient
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.exception.BusinessException
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

interface BaseReferenceValidator {
    fun validateDictCodes(typeCode: String, codes: List<String>, errorCode: Int)
    fun validateShopExists(shopCode: String)
}

object NoOpBaseReferenceValidator : BaseReferenceValidator {
    override fun validateDictCodes(typeCode: String, codes: List<String>, errorCode: Int) = Unit
    override fun validateShopExists(shopCode: String) = Unit
}

@Component
class FeignBaseReferenceValidator(
    private val baseDictFeignClient: BaseDictFeignClient,
    private val baseShopFeignClient: BaseShopFeignClient,
    @Value("\${waves.base.validation.enabled:false}")
    private val validationEnabled: Boolean = false,
) : BaseReferenceValidator {

    override fun validateDictCodes(typeCode: String, codes: List<String>, errorCode: Int) {
        if (!validationEnabled || codes.isEmpty()) return
        val result = baseDictFeignClient.validateCodes(typeCode, codes).unwrapOrThrow()
        if (!result.valid) {
            throw BusinessException(
                errorCode,
                "字典 $typeCode 存在无效编码: ${result.invalidCodes.joinToString(", ")}",
            )
        }
    }

    override fun validateShopExists(shopCode: String) {
        if (!validationEnabled) return
        baseShopFeignClient.getByShopCode(shopCode).unwrapOrThrow()
    }
}
