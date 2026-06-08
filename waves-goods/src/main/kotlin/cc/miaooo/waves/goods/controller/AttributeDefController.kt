package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.dto.CreateAttributeDefRequest
import cc.miaooo.waves.goods.dto.AttributeDefResponse
import cc.miaooo.waves.goods.service.AttributeDefService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/attr-def")
class AttributeDefController(private val attributeDefService: AttributeDefService) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreateAttributeDefRequest): ResponseDto<AttributeDefResponse> {
        return ResponseDto.success(attributeDefService.createAttributeDef(request))
    }

    @GetMapping("/{id}")
    fun getById(@PathVariable id: Long): ResponseDto<AttributeDefResponse> {
        return ResponseDto.success(attributeDefService.getAttributeDefById(id))
    }

    @GetMapping("/code/{code}")
    fun getByCode(@PathVariable code: String): ResponseDto<AttributeDefResponse> {
        return ResponseDto.success(attributeDefService.getAttributeDefByCode(code))
    }

    @GetMapping
    fun list(): ResponseDto<List<AttributeDefResponse>> {
        return ResponseDto.success(attributeDefService.listAttributeDefs())
    }

}
