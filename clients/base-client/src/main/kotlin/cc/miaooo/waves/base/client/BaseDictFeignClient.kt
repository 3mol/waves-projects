package cc.miaooo.waves.base.client

import cc.miaooo.waves.base.client.dto.DictOptionClientResponse
import cc.miaooo.waves.base.client.dto.DictValidationClientResponse
import cc.miaooo.waves.common.dto.ResponseDto
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam

@FeignClient(
    name = "waves-base",
    contextId = "baseDictFeignClient",
    url = "\${base.service.url:http://waves-base:8080}",
)
interface BaseDictFeignClient {

    @GetMapping("/api/base/dicts/{typeCode}/options")
    fun listOptions(
        @PathVariable("typeCode") typeCode: String,
    ): ResponseDto<List<DictOptionClientResponse>>

    @GetMapping("/api/base/dicts/{typeCode}/validate")
    fun validateCodes(
        @PathVariable("typeCode") typeCode: String,
        @RequestParam("codes") codes: List<String>,
    ): ResponseDto<DictValidationClientResponse>
}
