package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.dto.CreateAttributeDefRequest
import cc.miaooo.waves.goods.dto.UpdateAttributeDefRequest
import cc.miaooo.waves.goods.dto.AttributeDefResponse
import cc.miaooo.waves.goods.security.GoodsPermission
import cc.miaooo.waves.goods.security.RequirePermission
import cc.miaooo.waves.goods.service.AttributeDefService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/attr-def")
class AttributeDefController(private val attributeDefService: AttributeDefService) {

    @RequirePermission(GoodsPermission.ATTR_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateAttributeDefRequest): ResponseDto<AttributeDefResponse> {
        return ResponseDto.success(attributeDefService.createAttributeDef(request))
    }

    @RequirePermission(GoodsPermission.ATTR_READ)
    @GetMapping("/{id}")
    fun getById(@PathVariable id: Long): ResponseDto<AttributeDefResponse> {
        return ResponseDto.success(attributeDefService.getAttributeDefById(id))
    }

    @RequirePermission(GoodsPermission.ATTR_READ)
    @GetMapping("/code/{code}")
    fun getByCode(@PathVariable code: String): ResponseDto<AttributeDefResponse> {
        return ResponseDto.success(attributeDefService.getAttributeDefByCode(code))
    }

    @RequirePermission(GoodsPermission.ATTR_WRITE)
    @PutMapping("/code/{code}")
    fun updateByCode(
        @PathVariable code: String,
        @Valid @RequestBody request: UpdateAttributeDefRequest
    ): ResponseDto<AttributeDefResponse> {
        return ResponseDto.success(attributeDefService.updateAttributeDefByCode(code, request))
    }

    @RequirePermission(GoodsPermission.ATTR_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<AttributeDefResponse>> {
        return ResponseDto.success(attributeDefService.listAttributeDefs(PageRequest.of(page, size)))
    }

}
