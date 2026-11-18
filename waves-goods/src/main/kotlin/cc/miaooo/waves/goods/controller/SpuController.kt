package cc.miaooo.waves.goods.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.goods.dto.CreateSpuRequest
import cc.miaooo.waves.goods.dto.UpdateSpuRequest
import cc.miaooo.waves.goods.dto.SpuResponse
import cc.miaooo.waves.goods.dto.SpuDetailResponse
import cc.miaooo.waves.goods.dto.SpuOptionResponse
import cc.miaooo.waves.goods.service.SpuService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/spu")
class SpuController(private val spuService: SpuService) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreateSpuRequest): ResponseDto<SpuResponse> {
        return ResponseDto.success(spuService.createSpu(request))
    }

    /** 数据源检索（导入下拉/失焦校验用）：spuCode/name 模糊，limit 截断。 */
    @GetMapping("/options")
    fun options(
        @RequestParam(defaultValue = "") keyword: String,
        @RequestParam(defaultValue = "10") size: Int,
    ): ResponseDto<List<SpuOptionResponse>> {
        return ResponseDto.success(spuService.searchOptions(keyword, size))
    }

    @GetMapping("/{id}")
    fun getById(@PathVariable id: Long): ResponseDto<SpuDetailResponse> {
        return ResponseDto.success(spuService.getSpuById(id))
    }

    @GetMapping("/code/{spuCode}")
    fun getByCode(@PathVariable spuCode: String): ResponseDto<SpuResponse> {
        return ResponseDto.success(spuService.getSpuByCode(spuCode))
    }

    @PutMapping("/code/{spuCode}")
    fun updateByCode(
        @PathVariable spuCode: String,
        @Valid @RequestBody request: UpdateSpuRequest
    ): ResponseDto<SpuResponse> {
        return ResponseDto.success(spuService.updateSpuByCode(spuCode, request))
    }

    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<SpuResponse>> {
        return ResponseDto.success(spuService.listSpus(PageRequest.of(page, size)))
    }

    @PutMapping("/{id}/status")
    fun updateStatus(@PathVariable id: Long, @RequestBody body: Map<String, Int>): ResponseDto<SpuResponse> {
        val status = body["status"] ?: 0
        return ResponseDto.success(spuService.updateStatus(id, status))
    }

}
