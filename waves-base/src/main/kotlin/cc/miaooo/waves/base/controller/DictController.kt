package cc.miaooo.waves.base.controller

import cc.miaooo.waves.base.dto.CreateDictItemRequest
import cc.miaooo.waves.base.dto.CreateDictTypeRequest
import cc.miaooo.waves.base.dto.DictItemResponse
import cc.miaooo.waves.base.dto.DictOptionResponse
import cc.miaooo.waves.base.dto.DictTypeResponse
import cc.miaooo.waves.base.dto.DictValidationResponse
import cc.miaooo.waves.base.dto.UpdateDictItemRequest
import cc.miaooo.waves.base.dto.UpdateDictTypeRequest
import cc.miaooo.waves.base.security.BaseDomainPermission
import cc.miaooo.waves.base.security.RequirePermission
import cc.miaooo.waves.base.service.DictService
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/base/dicts")
class DictController(
    private val dictService: DictService,
) {

    @RequirePermission(BaseDomainPermission.DICT_READ)
    @GetMapping("/types")
    fun listTypes(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) status: Int?,
        @RequestParam(required = false) keyword: String?,
    ): ResponseDto<PageResponse<DictTypeResponse>> {
        return ResponseDto.success(dictService.listTypes(PageRequest.of(page, size), status, keyword))
    }

    @RequirePermission(BaseDomainPermission.DICT_WRITE)
    @PostMapping("/types")
    fun createType(
        @Valid @RequestBody request: CreateDictTypeRequest,
    ): ResponseDto<DictTypeResponse> {
        return ResponseDto.success(dictService.createType(request))
    }

    @RequirePermission(BaseDomainPermission.DICT_READ)
    @GetMapping("/types/{code}")
    fun getType(@PathVariable code: String): ResponseDto<DictTypeResponse> {
        return ResponseDto.success(dictService.getType(code))
    }

    @RequirePermission(BaseDomainPermission.DICT_WRITE)
    @PutMapping("/types/{code}")
    fun updateType(
        @PathVariable code: String,
        @Valid @RequestBody request: UpdateDictTypeRequest,
    ): ResponseDto<DictTypeResponse> {
        return ResponseDto.success(dictService.updateType(code, request))
    }

    @RequirePermission(BaseDomainPermission.DICT_READ)
    @GetMapping("/{typeCode}/items")
    fun listItems(
        @PathVariable typeCode: String,
        @RequestParam(required = false) status: Int?,
    ): ResponseDto<List<DictItemResponse>> {
        return ResponseDto.success(dictService.listItems(typeCode, status))
    }

    @RequirePermission(BaseDomainPermission.DICT_WRITE)
    @PostMapping("/{typeCode}/items")
    fun createItem(
        @PathVariable typeCode: String,
        @Valid @RequestBody request: CreateDictItemRequest,
    ): ResponseDto<DictItemResponse> {
        return ResponseDto.success(dictService.createItem(typeCode, request))
    }

    @RequirePermission(BaseDomainPermission.DICT_WRITE)
    @PutMapping("/{typeCode}/items/{itemCode}")
    fun updateItem(
        @PathVariable typeCode: String,
        @PathVariable itemCode: String,
        @Valid @RequestBody request: UpdateDictItemRequest,
    ): ResponseDto<DictItemResponse> {
        return ResponseDto.success(dictService.updateItem(typeCode, itemCode, request))
    }

    @RequirePermission(BaseDomainPermission.DICT_READ)
    @GetMapping("/{typeCode}/options")
    fun listOptions(@PathVariable typeCode: String): ResponseDto<List<DictOptionResponse>> {
        return ResponseDto.success(dictService.listOptions(typeCode))
    }

    @RequirePermission(BaseDomainPermission.DICT_READ)
    @GetMapping("/{typeCode}/validate")
    fun validateCodes(
        @PathVariable typeCode: String,
        @RequestParam("codes") codes: List<String>,
    ): ResponseDto<DictValidationResponse> {
        return ResponseDto.success(dictService.validateCodes(typeCode, codes))
    }
}
