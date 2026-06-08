package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.dto.CreateAttributeGroupRequest
import cc.miaooo.waves.goods.dto.AttributeGroupResponse
import cc.miaooo.waves.goods.service.AttributeGroupService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/attr-group")
class AttributeGroupController(private val attributeGroupService: AttributeGroupService) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreateAttributeGroupRequest): ResponseDto<AttributeGroupResponse> {
        return ResponseDto.success(attributeGroupService.createAttributeGroup(request))
    }

    @GetMapping("/{id}")
    fun getById(@PathVariable id: Long): ResponseDto<AttributeGroupResponse> {
        return ResponseDto.success(attributeGroupService.getAttributeGroupById(id))
    }

    @GetMapping
    fun list(): ResponseDto<List<AttributeGroupResponse>> {
        return ResponseDto.success(attributeGroupService.listAttributeGroups())
    }

}
